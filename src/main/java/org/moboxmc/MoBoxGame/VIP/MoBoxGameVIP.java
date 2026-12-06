package org.moboxmc.MoBoxGame.VIP;

import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import org.moboxmc.MoBoxGame.Lib.Config.Config;
import org.moboxmc.MoBoxGame.Lib.Config.ConfigException;
import org.moboxmc.MoBoxGame.Lib.Config.ConfigTemplate;
import org.moboxmc.MoBoxGame.Lib.Config.YamlConfig;
import org.moboxmc.MoBoxGame.Lib.Config.YamlConfigService;
import org.moboxmc.MoBoxGame.Lib.Message.MessageService;
import org.moboxmc.MoBoxGame.Lib.MoBoxGameLib;
import org.moboxmc.MoBoxGame.Lib.Platform.LibLogger;
import org.moboxmc.MoBoxGame.Lib.Spigot.SpigotPlatformAdapter;
import org.moboxmc.MoBoxGame.VIP.API.VipApi;
import org.moboxmc.MoBoxGame.VIP.API.VipLevel;
import org.moboxmc.MoBoxGame.VIP.Command.VipAdminCommand;
import org.moboxmc.MoBoxGame.VIP.Command.VipCommand;
import org.moboxmc.MoBoxGame.VIP.Config.DatabaseSettings;
import org.moboxmc.MoBoxGame.VIP.Config.VipConfigMigration;
import org.moboxmc.MoBoxGame.VIP.Config.VipLevelCatalog;
import org.moboxmc.MoBoxGame.VIP.Config.VipSettings;
import org.moboxmc.MoBoxGame.VIP.Database.MySqlVipRepository;
import org.moboxmc.MoBoxGame.VIP.Integration.LuckPermsSync;
import org.moboxmc.MoBoxGame.VIP.Listener.PlayerJoinListener;
import org.moboxmc.MoBoxGame.VIP.Service.VipServiceImpl;
import org.moboxmc.MoBoxGame.VIP.Util.TimeFormats;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.logging.Level;

/**
 * MoBoxGame-VIP 插件入口。
 */
public final class MoBoxGameVIP extends JavaPlugin {
    private YamlConfigService configService;
    private YamlConfig vipConfig;
    private YamlConfig mysqlConfig;
    private SpigotPlatformAdapter platform;
    private MoBoxGameLib lib;
    private LibLogger logger;
    private MessageService messages;
    private VipSettings settings;
    private DatabaseSettings databaseSettings;
    private VipLevelCatalog levelCatalog;
    private MySqlVipRepository repository;
    private LuckPermsSync luckPermsSync;
    private VipServiceImpl service;
    private ZoneId zoneId;
    private volatile boolean lastReloadDatabaseChanged;

    @Override
    public void onEnable() {
        lastReloadDatabaseChanged = false;
        try {
            initializeFiles();
            initializeCore();
            initializeStorage();
            initializeService();
            registerCommandsAndEvents();
            logger.info("MoBoxGame-VIP " + getDescription().getVersion()
                    + " 已启用，等级数 " + levelCatalog.getLevels().size()
                    + "，数据库表前缀 " + databaseSettings.getTablePrefix());
        } catch (Exception e) {
            if (logger != null) {
                logger.error("MoBoxGame-VIP 启动失败",e);
            } else {
                getLogger().log(Level.SEVERE,"MoBoxGame-VIP 启动失败",e);
            }
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    private void initializeFiles() throws IOException {
        if (!getDataFolder().exists() && !getDataFolder().mkdirs()) {
            throw new IOException("无法创建插件数据目录：" + getDataFolder());
        }
        configService = new YamlConfigService(getDataFolder().toPath(),
                "moboxgame/vip/config.yml","moboxgame/vip/messages.yml");
        Path configPath = configService.getDataDirectory().resolve("config.yml");
        if (VipConfigMigration.migrate(configPath)) {
            getLogger().info("已将 config.yml 迁移到配置版本 "
                    + VipConfigMigration.CURRENT_CONFIG_VERSION);
        }
        configService.reload();
        VipConfigMigration.requireCurrent(configService.getConfig(),"config.yml");
        this.settings = VipSettings.fromConfig(configService.getConfig());

        Path vipPath = resolveDataFile(settings.getVipFile(),"vip.yml");
        Path mysqlPath = resolveDataFile(settings.getMysqlFile(),"mysql.yml");
        ConfigTemplate.copyIfMissing(vipPath,"moboxgame/vip/vip.yml");
        ConfigTemplate.copyIfMissing(mysqlPath,"moboxgame/vip/mysql.yml");
        if (VipConfigMigration.migrate(vipPath)) {
            getLogger().info("已将 vip.yml 迁移到配置版本 "
                    + VipConfigMigration.CURRENT_CONFIG_VERSION);
        }
        if (VipConfigMigration.migrate(mysqlPath)) {
            getLogger().info("已将 mysql.yml 迁移到配置版本 "
                    + VipConfigMigration.CURRENT_CONFIG_VERSION);
        }
        this.vipConfig = new YamlConfig(vipPath,new Yaml(new SafeConstructor()));
        this.mysqlConfig = new YamlConfig(mysqlPath,new Yaml(new SafeConstructor()));
        VipConfigMigration.requireCurrent(vipConfig,"vip.yml");
        VipConfigMigration.requireCurrent(mysqlConfig,"mysql.yml");
        this.levelCatalog = VipLevelCatalog.fromConfig(vipConfig);
        this.databaseSettings = DatabaseSettings.fromConfig(mysqlConfig);
        this.zoneId = TimeFormats.parseZone(settings.getDailyRewardTimeZone());
    }
    private void initializeCore() {
        String serverId = configService.getConfig().getString("server-id","vip-01");
        this.platform = new SpigotPlatformAdapter(this,serverId);
        this.lib = new MoBoxGameLib(platform,configService);
        this.lib.start();
        this.logger = platform.getLogger();
        this.messages = lib.getMessages();
        this.luckPermsSync = null;
        boolean available = false;
        if (settings.isLuckPermsEnabled()) {
            if (getServer().getPluginManager().getPlugin("LuckPerms") != null) {
                this.luckPermsSync = new LuckPermsSync(logger);
                available = luckPermsSync.initialize(levelCatalog.getManagedGroups());
            }
            if (!available) {
                if (settings.isLuckPermsFailOnMissing()) {
                    throw new IllegalStateException("LuckPerms 不可用，VIP 组同步无法启动");
                }
                logger.warn("LuckPerms 不可用，插件将只维护 MySQL VIP 数据");
            } else {
                checkLuckPermsGroups();
            }
        }
    }

    private void initializeStorage() throws Exception {
        this.repository = new MySqlVipRepository(databaseSettings);
        this.repository.initialize();
        logger.info("MySQL VIP 存储已连接：" + databaseSettings.getHost()
                + ":" + databaseSettings.getPort() + "/" + databaseSettings.getDatabase());
    }

    private void initializeService() {
        this.service = new VipServiceImpl(this,repository,luckPermsSync,messages,
                settings,levelCatalog,logger);
        this.service.start();
        getServer().getServicesManager().register(VipApi.class,service,this,ServicePriority.Normal);
    }

    private void registerCommandsAndEvents() {
        VipCommand vipCommand = new VipCommand(this,service,messages,logger);
        VipAdminCommand adminCommand = new VipAdminCommand(this,service,messages,logger);
        PluginCommand vip = getCommand("vip");
        if (vip != null) {
            vip.setExecutor(vipCommand);
            vip.setTabCompleter(vipCommand);
        }
        PluginCommand vipAdmin = getCommand("vipadmin");
        if (vipAdmin != null) {
            vipAdmin.setExecutor(adminCommand);
            vipAdmin.setTabCompleter(adminCommand);
        }
        getServer().getPluginManager().registerEvents(
                new PlayerJoinListener(this,service,messages,logger),this);
    }

    /**
     * 热重载等级、消息和安全项。MySQL 连接参数只在下次重启生效。
     */
    public boolean reloadPluginConfig() {
        Path configPath = configService.getDataDirectory().resolve("config.yml");
        if (VipConfigMigration.migrate(configPath)) {
            logger.info("已将 config.yml 迁移到配置版本 "
                    + VipConfigMigration.CURRENT_CONFIG_VERSION);
        }
        lib.reload();
        Config rawConfig = configService.getConfig();
        VipConfigMigration.requireCurrent(rawConfig,"config.yml");
        VipSettings newSettings = VipSettings.fromConfig(rawConfig);

        Path vipPath = resolveDataFile(newSettings.getVipFile(),"vip.yml");
        Path mysqlPath = resolveDataFile(newSettings.getMysqlFile(),"mysql.yml");
        ConfigTemplate.copyIfMissing(vipPath,"moboxgame/vip/vip.yml");
        ConfigTemplate.copyIfMissing(mysqlPath,"moboxgame/vip/mysql.yml");
        if (VipConfigMigration.migrate(vipPath)) {
            logger.info("已将 vip.yml 迁移到配置版本 "
                    + VipConfigMigration.CURRENT_CONFIG_VERSION);
        }
        if (VipConfigMigration.migrate(mysqlPath)) {
            logger.info("已将 mysql.yml 迁移到配置版本 "
                    + VipConfigMigration.CURRENT_CONFIG_VERSION);
        }
        YamlConfig newVipConfig = new YamlConfig(vipPath,new Yaml(new SafeConstructor()));
        YamlConfig newMysqlConfig = new YamlConfig(mysqlPath,new Yaml(new SafeConstructor()));
        VipConfigMigration.requireCurrent(newVipConfig,"vip.yml");
        VipConfigMigration.requireCurrent(newMysqlConfig,"mysql.yml");
        VipLevelCatalog newCatalog = VipLevelCatalog.fromConfig(newVipConfig);
        DatabaseSettings newDatabaseSettings = DatabaseSettings.fromConfig(newMysqlConfig);
        boolean databaseChanged = !databaseSettings.connectionFingerprint()
                .equals(newDatabaseSettings.connectionFingerprint());
        ZoneId newZoneId = TimeFormats.parseZone(newSettings.getDailyRewardTimeZone());

        this.settings = newSettings;
        this.vipConfig = newVipConfig;
        this.mysqlConfig = newMysqlConfig;
        this.levelCatalog = newCatalog;
        this.zoneId = newZoneId;
        this.lastReloadDatabaseChanged = databaseChanged;
        this.service.reload(newSettings,newCatalog);
        if (settings.isLuckPermsEnabled() && luckPermsSync != null && luckPermsSync.isAvailable()) {
            luckPermsSync.updateManagedGroups(newCatalog.getManagedGroups());
            checkLuckPermsGroups();
        }
        return true;
    }

    private void checkLuckPermsGroups() {
        for (VipLevel level : levelCatalog.asList()) {
            if (luckPermsSync != null && luckPermsSync.isAvailable()
                    && !luckPermsSync.groupExists(level.getGroup())) {
                logger.warn("LuckPerms 组不存在，请先创建：" + level.getGroup());
            }
        }
    }

    private Path resolveDataFile(String fileName, String fallback) {
        String value = fileName == null || fileName.trim().isEmpty() ? fallback : fileName.trim();
        Path dataDirectory = getDataFolder().toPath().toAbsolutePath().normalize();
        Path resolved = dataDirectory.resolve(value).normalize();
        if (!resolved.startsWith(dataDirectory)) {
            throw new ConfigException("配置文件必须位于插件数据目录内：" + value);
        }
        Path parent = resolved.getParent();
        if (parent != null) {
            try {
                Files.createDirectories(parent);
            } catch (IOException e) {
                throw new ConfigException("创建配置目录失败：" + parent,e);
            }
        }
        return resolved;
    }

    @Override
    public void onDisable() {
        if (service != null) {
            service.shutdown();
        }
        if (repository != null) {
            repository.close();
        }
        if (lib != null) {
            lib.stop();
        }
        if (service != null) {
            getServer().getServicesManager().unregister(VipApi.class,service);
        }
        if (logger != null) {
            logger.info("MoBoxGame-VIP 已停止");
        } else {
            getLogger().info("MoBoxGame-VIP 已停止");
        }
    }

    public VipSettings getSettings() {
        return settings;
    }

    public VipLevelCatalog getLevelCatalog() {
        return levelCatalog;
    }

    public ZoneId getZoneId() {
        return zoneId;
    }

    public MessageService getMessages() {
        return messages;
    }

    public boolean isDailyRewardEnabled() {
        return settings != null && settings.isDailyRewardEnabled();
    }

    public boolean isLastReloadDatabaseChanged() {
        return lastReloadDatabaseChanged;
    }
}