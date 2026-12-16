package org.moboxmc.MoBoxGame.VIP.Config;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.moboxmc.MoBoxGame.Lib.Config.ConfigTemplate;
import org.moboxmc.MoBoxGame.Lib.Config.YamlConfig;
import org.moboxmc.MoBoxGame.Lib.Config.YamlConfigService;
import org.moboxmc.MoBoxGame.Lib.Message.MessageService;
import org.moboxmc.MoBoxGame.Lib.Message.YamlMessageService;
import org.moboxmc.MoBoxGame.VIP.API.VipApi;
import org.moboxmc.MoBoxGame.VIP.PermissionNodes;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Scanner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class VipConfigBootstrapTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void releasesAndParsesAllTemplates() throws Exception {
        Path dataDirectory = temporaryFolder.newFolder("MoBoxGame-VIP").toPath();
        YamlConfigService service = new YamlConfigService(dataDirectory,
                "moboxgame/vip/config.yml","moboxgame/vip/messages.yml");
        VipSettings settings = VipSettings.fromConfig(service.getConfig());

        Path vipPath = dataDirectory.resolve(settings.getVipFile());
        Path mysqlPath = dataDirectory.resolve(settings.getMysqlFile());
        assertTrue(ConfigTemplate.copyIfMissing(vipPath,"moboxgame/vip/vip.yml"));
        assertTrue(ConfigTemplate.copyIfMissing(mysqlPath,"moboxgame/vip/mysql.yml"));

        YamlConfig vipConfig = new YamlConfig(vipPath);
        YamlConfig mysqlConfig = new YamlConfig(mysqlPath);
        VipLevelCatalog catalog = VipLevelCatalog.fromConfig(vipConfig);
        DatabaseSettings database = DatabaseSettings.fromConfig(mysqlConfig);

        VipConfigMigration.requireCurrent(service.getConfig(),"config.yml");
        VipConfigMigration.requireCurrent(vipConfig,"vip.yml");
        VipConfigMigration.requireCurrent(mysqlConfig,"mysql.yml");
        assertEquals(2,service.getConfig().getInt("config-version",-1));

        assertEquals(PermissionNodes.VIP_ADMIN,
                service.getConfig().getString("permissions.admin",""));
        assertEquals(VipApi.DEFAULT_LEVEL_COUNT,catalog.getLevels().size());
        assertEquals(6,catalog.getMaxLevel());
        assertFalse(settings.isDailyRewardEnabled());
        assertEquals(3600,settings.getSwitchCooldownSeconds());
        assertEquals("moboxgame",database.getDatabase());
        assertEquals("mg_",database.getTablePrefix());

        MessageService messages = new YamlMessageService(service.getMessages());
        assertTrue(messages.contains("vip.status.header"));
        assertTrue(messages.contains("vip.switch.cooldown"));
        assertTrue(messages.contains("admin.info.balance-line"));
        assertEquals("&b[MoBoxGame] &r",messages.raw("prefix"));
        assertPluginDependsOnSharedLib();
    }

    @Test
    public void oldConfigMissingSwitchCooldownUsesDefault() throws Exception {
        Path file = temporaryFolder.newFile("old-config.yml").toPath();
        Files.write(file,Arrays.asList(
                "config-version: 2"
        ),StandardCharsets.UTF_8);

        VipSettings settings = VipSettings.fromConfig(new YamlConfig(file));

        assertEquals(3600,settings.getSwitchCooldownSeconds());
        assertEquals(3600000L,settings.getSwitchCooldownMillis());
    }

    private void assertPluginDependsOnSharedLib() {
        InputStream input = getClass().getClassLoader().getResourceAsStream("plugin.yml");
        assertNotNull(input);
        Scanner scanner = new Scanner(input,"UTF-8").useDelimiter("\\A");
        try {
            String descriptor = scanner.hasNext() ? scanner.next() : "";
            assertTrue(descriptor.contains("depend: [MoBoxGame-Lib]"));
            assertTrue(descriptor.contains("moboxgame.vip.vip:"));
            assertTrue(descriptor.contains("moboxgame.vip.vip_plus:"));
            assertTrue(descriptor.contains("moboxgame.vip.svip:"));
            assertTrue(descriptor.contains("moboxgame.vip.svip_plus:"));
            assertTrue(descriptor.contains("moboxgame.vip.mvp:"));
            assertTrue(descriptor.contains("moboxgame.vip.mvp_plus:"));
        } finally {
            scanner.close();
        }
    }
}
