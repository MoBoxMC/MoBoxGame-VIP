package org.moboxmc.MoBoxGame.VIP.Service;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.moboxmc.MoBoxGame.Lib.Message.ColorCode;
import org.moboxmc.MoBoxGame.Lib.Message.MessageService;
import org.moboxmc.MoBoxGame.Lib.Platform.LibLogger;
import org.moboxmc.MoBoxGame.VIP.API.VipApi;
import org.moboxmc.MoBoxGame.VIP.API.VipDailyRewardCode;
import org.moboxmc.MoBoxGame.VIP.API.VipDailyRewardResult;
import org.moboxmc.MoBoxGame.VIP.API.VipGrant;
import org.moboxmc.MoBoxGame.VIP.API.VipLevel;
import org.moboxmc.MoBoxGame.VIP.API.VipOperationCode;
import org.moboxmc.MoBoxGame.VIP.API.VipOperationResult;
import org.moboxmc.MoBoxGame.VIP.API.VipStatus;
import org.moboxmc.MoBoxGame.VIP.Config.VipLevelCatalog;
import org.moboxmc.MoBoxGame.VIP.Config.VipSettings;
import org.moboxmc.MoBoxGame.VIP.Database.VipGrantRecord;
import org.moboxmc.MoBoxGame.VIP.Database.VipRepository;
import org.moboxmc.MoBoxGame.VIP.Integration.LuckPermsSync;
import org.moboxmc.MoBoxGame.VIP.MoBoxGameVIP;
import org.moboxmc.MoBoxGame.VIP.Util.TimeFormats;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class VipServiceImpl implements VipApi {
    private final MoBoxGameVIP plugin;
    private final VipRepository repository;
    private final LuckPermsSync luckPerms;
    private final MessageService messages;
    private final LibLogger logger;
    private final ExecutorService databaseExecutor;
    private final ScheduledExecutorService maintenanceExecutor;
    private final ConcurrentMap<UUID,CachedVip> cache;
    private final AtomicBoolean refreshRunning;
    private volatile VipSettings settings;
    private volatile VipLevelCatalog catalog;
    private volatile ZoneId zoneId;
    private volatile ScheduledFuture<?> maintenanceTask;

    public VipServiceImpl(MoBoxGameVIP plugin, VipRepository repository, LuckPermsSync luckPerms,
                          MessageService messages, VipSettings settings, VipLevelCatalog catalog, LibLogger logger) {
        this.plugin = plugin;
        this.repository = repository;
        this.luckPerms = luckPerms;
        this.messages = messages;
        this.logger = logger;
        this.settings = settings;
        this.catalog = catalog;
        this.zoneId = TimeFormats.parseZone(settings.getDailyRewardTimeZone());
        this.databaseExecutor = Executors.newFixedThreadPool(2,new NamedThreadFactory("MoBoxGame-VIP-DB"));
        this.maintenanceExecutor = Executors.newSingleThreadScheduledExecutor(
                new NamedThreadFactory("MoBoxGame-VIP-Sync"));
        this.cache = new ConcurrentHashMap<UUID,CachedVip>();
        this.refreshRunning = new AtomicBoolean(false);
    }

    public void start() { scheduleMaintenance(); }

    public void reload(VipSettings newSettings, VipLevelCatalog newCatalog) {
        this.settings = newSettings;
        this.catalog = newCatalog;
        this.zoneId = TimeFormats.parseZone(newSettings.getDailyRewardTimeZone());
        if (this.luckPerms != null) { this.luckPerms.updateManagedGroups(newCatalog.getManagedGroups()); }
        scheduleMaintenance();
        for (Player player : Bukkit.getOnlinePlayers()) { syncLuckPerms(player.getUniqueId()); }
    }

    public void shutdown() {
        ScheduledFuture<?> task = maintenanceTask;
        if (task != null) { task.cancel(true); }
        maintenanceExecutor.shutdownNow();
        databaseExecutor.shutdownNow();
        cache.clear();
    }

    private void scheduleMaintenance() {
        ScheduledFuture<?> previous = maintenanceTask;
        if (previous != null) { previous.cancel(false); }
        long interval = settings.getExpiryCheckIntervalSeconds();
        maintenanceTask = maintenanceExecutor.scheduleWithFixedDelay(new Runnable() {
            @Override public void run() { refreshOnlineAndExpire(); }
        },interval,interval,TimeUnit.SECONDS);
    }
    private void refreshOnlineAndExpire() {
        if (!refreshRunning.compareAndSet(false,true)) { return; }
        try {
            long now = System.currentTimeMillis();
            try {
                int changed = repository.synchronizeExpiredProfiles(now);
                if (changed > 0) { logger.info("已同步 " + changed + " 个到期 VIP 兼容镜像"); }
            } catch (Exception e) {
                logger.error("检查 VIP 到期失败",e);
            }
            Collection<? extends Player> online = Bukkit.getOnlinePlayers();
            for (Player player : online) {
                UUID uuid = player.getUniqueId();
                CachedVip oldEntry = cache.get(uuid);
                VipStatus oldStatus = oldEntry == null ? null : oldEntry.getStatus(uuid);
                try {
                    List<VipGrant> grants = toGrants(repository.loadActiveGrants(uuid,player.getName(),now));
                    CachedVip newEntry = new CachedVip(player.getName(),grants,now);
                    VipStatus newStatus = newEntry.getStatus(uuid);
                    cache.put(uuid,newEntry);
                    boolean expiredNow = oldStatus != null && oldStatus.getLevel() > 0
                            && newStatus.getLevel() < oldStatus.getLevel();
                    if (expiredNow) { notifyExpiry(player); }
                    String oldGroup = groupFor(oldStatus,now);
                    String newGroup = groupFor(newStatus,now);
                    if (!oldGroup.equalsIgnoreCase(newGroup)) { applyLuckPerms(uuid,newGroup); }
                } catch (Exception e) {
                    logger.error("刷新在线玩家 VIP 失败：" + player.getName(),e);
                }
            }
        } finally {
            refreshRunning.set(false);
        }
    }

    private void notifyExpiry(final Player player) {
        if (!settings.isExpiryNotifyPlayer()) { return; }
        plugin.getServer().getScheduler().runTask(plugin,new Runnable() {
            @Override public void run() {
                if (player.isOnline()) { player.sendMessage(messages.getWithPrefix("vip.expired")); }
            }
        });
    }

    private CachedVip normalizedEntry(UUID uuid, long now) {
        CachedVip entry = cache.get(uuid);
        if (entry == null) { return null; }
        List<VipGrant> active = VipGrantSelection.activeSorted(entry.getGrants(),now);
        if (active.size() == entry.getGrants().size()) { return entry; }
        return new CachedVip(entry.getUsername(),active,entry.getLoadedAt());
    }

    @Override public VipStatus getStatus(UUID uuid) {
        if (uuid == null) { return VipStatus.empty(null,""); }
        CachedVip entry = normalizedEntry(uuid,System.currentTimeMillis());
        return entry == null ? VipStatus.empty(uuid,"") : entry.getStatus(uuid);
    }

    @Override public VipLevel getLevel(int level) { return catalog.get(level); }

    @Override public List<VipGrant> getActiveGrants(UUID uuid) {
        if (uuid == null) { return Collections.emptyList(); }
        CachedVip entry = normalizedEntry(uuid,System.currentTimeMillis());
        return entry == null ? Collections.<VipGrant>emptyList() : entry.getGrants();
    }

    @Override public CompletableFuture<VipStatus> load(final UUID uuid, final String username) {
        return loadEntry(uuid,username).thenApply(new java.util.function.Function<CachedVip,VipStatus>() {
            @Override public VipStatus apply(CachedVip entry) {
                cache.put(uuid,entry);
                if (Bukkit.getPlayer(uuid) != null && settings.isSyncLuckPermsOnJoin()) { syncLuckPerms(uuid); }
                return entry.getStatus(uuid);
            }
        });
    }

    @Override public CompletableFuture<List<VipGrant>> loadActiveGrants(final UUID uuid, final String username) {
        return loadEntry(uuid,username).thenApply(new java.util.function.Function<CachedVip,List<VipGrant>>() {
            @Override public List<VipGrant> apply(CachedVip entry) {
                cache.put(uuid,entry);
                return entry.getGrants();
            }
        });
    }

    private CompletableFuture<CachedVip> loadEntry(final UUID uuid, final String username) {
        if (uuid == null) {
            CompletableFuture<CachedVip> failed = new CompletableFuture<CachedVip>();
            failed.completeExceptionally(new IllegalArgumentException("玩家 UUID 不能为空"));
            return failed;
        }
        final String safeName = username == null ? "" : username;
        return CompletableFuture.supplyAsync(new java.util.function.Supplier<CachedVip>() {
            @Override public CachedVip get() {
                try {
                    long now = System.currentTimeMillis();
                    List<VipGrant> grants = toGrants(repository.loadActiveGrants(uuid,safeName,now));
                    return new CachedVip(safeName,grants,now);
                } catch (Exception e) {
                    throw new RuntimeException("加载 VIP 数据失败",e);
                }
            }
        },databaseExecutor);
    }
    @Override public double getMultiplier(UUID uuid) {
        VipStatus status = getStatus(uuid);
        if (!status.isActive(System.currentTimeMillis())) { return 1.0D; }
        VipLevel level = catalog.get(status.getLevel());
        return level == null ? 1.0D : level.getMultiplier();
    }

    @Override public double applyMultiplier(UUID uuid, double baseAmount) { return baseAmount * getMultiplier(uuid); }

    @Override public boolean hasJoinFull(UUID uuid) {
        VipStatus status = getStatus(uuid);
        if (!status.isActive(System.currentTimeMillis())) { return false; }
        VipLevel level = catalog.get(status.getLevel());
        if (level != null && level.isJoinFull()) { return true; }
        Player player = Bukkit.getPlayer(uuid);
        return player != null && player.hasPermission(settings.getJoinFullPermission());
    }

    @Override public boolean hasPriorityQueue(UUID uuid) {
        VipStatus status = getStatus(uuid);
        return status.isActive(System.currentTimeMillis())
                && catalog.get(status.getLevel()) != null
                && catalog.get(status.getLevel()).getQueuePriority() > 0;
    }

    @Override public int getQueuePriority(UUID uuid) {
        VipStatus status = getStatus(uuid);
        if (!status.isActive(System.currentTimeMillis())) { return 0; }
        VipLevel level = catalog.get(status.getLevel());
        return level == null ? 0 : level.getQueuePriority();
    }

    @Override public CompletableFuture<VipOperationResult> set(final UUID uuid, final String username,
                                                               final int level, final long expiresAt,
                                                               final String source, final String operator) {
        if (uuid == null) { return invalidPlayer(); }
        long now = System.currentTimeMillis();
        if (level < 0) { return invalidLevel(uuid); }
        if (level > 0 && catalog.get(level) == null) { return invalidLevel(uuid); }
        if (level > 0 && expiresAt <= now) {
            return completedOperation(VipOperationResult.failure(VipOperationCode.INVALID_EXPIRY,getStatus(uuid),"到期时间无效"));
        }
        return CompletableFuture.supplyAsync(new java.util.function.Supplier<VipOperationResult>() {
            @Override public VipOperationResult get() {
                try {
                    if (level == 0) {
                        return applyMutation(uuid,username,repository.revoke(uuid,username,
                                System.currentTimeMillis(),safe(source,"admin"),safe(operator,"console")));
                    }
                    return applyMutation(uuid,username,repository.set(uuid,username,level,expiresAt,
                            System.currentTimeMillis(),safe(source,"admin"),safe(operator,"console")));
                } catch (Exception e) {
                    return databaseFailure("设置 VIP 失败",e);
                }
            }
        },databaseExecutor);
    }

    @Override public CompletableFuture<VipOperationResult> grant(final UUID uuid, final String username,
                                                                  final int level, final long durationMillis,
                                                                  final String source, final String operator) {
        if (uuid == null) { return invalidPlayer(); }
        if (catalog.get(level) == null) { return invalidLevel(uuid); }
        if (durationMillis <= 0L) { return invalidDuration(uuid); }
        return CompletableFuture.supplyAsync(new java.util.function.Supplier<VipOperationResult>() {
            @Override public VipOperationResult get() {
                try {
                    return applyMutation(uuid,username,repository.grant(uuid,username,level,durationMillis,
                            System.currentTimeMillis(),safe(source,"admin"),safe(operator,"console")));
                } catch (Exception e) {
                    return databaseFailure("授予 VIP 失败",e);
                }
            }
        },databaseExecutor);
    }

    @Override public CompletableFuture<VipOperationResult> extend(final UUID uuid, final String username,
                                                                   final long durationMillis,
                                                                   final String source, final String operator) {
        if (uuid == null) { return invalidPlayer(); }
        if (durationMillis <= 0L) { return invalidDuration(uuid); }
        return CompletableFuture.supplyAsync(new java.util.function.Supplier<VipOperationResult>() {
            @Override public VipOperationResult get() {
                try {
                    List<VipGrantRecord> records = repository.extend(uuid,username,durationMillis,
                            System.currentTimeMillis(),safe(source,"admin"),safe(operator,"console"));
                    if (records == null) {
                        return VipOperationResult.failure(VipOperationCode.NOT_ACTIVE,getStatus(uuid),"当前没有有效 VIP");
                    }
                    return applyMutation(uuid,username,records);
                } catch (Exception e) {
                    return databaseFailure("延长 VIP 失败",e);
                }
            }
        },databaseExecutor);
    }
    @Override public CompletableFuture<VipOperationResult> revoke(final UUID uuid, final String username,
                                                                   final String source, final String operator) {
        if (uuid == null) { return invalidPlayer(); }
        return CompletableFuture.supplyAsync(new java.util.function.Supplier<VipOperationResult>() {
            @Override public VipOperationResult get() {
                try {
                    return applyMutation(uuid,username,repository.revoke(uuid,username,
                            System.currentTimeMillis(),safe(source,"admin"),safe(operator,"console")));
                } catch (Exception e) {
                    return databaseFailure("撤销 VIP 失败",e);
                }
            }
        },databaseExecutor);
    }

    @Override public CompletableFuture<VipOperationResult> revokeLevel(final UUID uuid, final String username,
                                                                        final int level, final String source,
                                                                        final String operator) {
        if (uuid == null) { return invalidPlayer(); }
        if (catalog.get(level) == null) { return invalidLevel(uuid); }
        return CompletableFuture.supplyAsync(new java.util.function.Supplier<VipOperationResult>() {
            @Override public VipOperationResult get() {
                try {
                    return applyMutation(uuid,username,repository.revokeLevel(uuid,username,level,
                            System.currentTimeMillis(),safe(source,"admin"),safe(operator,"console")));
                } catch (Exception e) {
                    return databaseFailure("撤销 VIP 等级失败",e);
                }
            }
        },databaseExecutor);
    }

    @Override public CompletableFuture<VipDailyRewardResult> claimDailyReward(final UUID uuid, final String username) {
        if (!settings.isDailyRewardEnabled()) {
            return completedDaily(new VipDailyRewardResult(VipDailyRewardCode.NOT_CONFIGURED,"","每日奖励未启用"));
        }
        final VipStatus status = getStatus(uuid);
        if (!status.isActive(System.currentTimeMillis())) {
            return completedDaily(new VipDailyRewardResult(VipDailyRewardCode.NOT_VIP,"","没有有效 VIP"));
        }
        final VipLevel level = catalog.get(status.getLevel());
        if (level == null || !level.hasDailyReward()) {
            return completedDaily(new VipDailyRewardResult(VipDailyRewardCode.NOT_CONFIGURED,"","等级未配置每日奖励"));
        }
        if (Bukkit.getPlayer(uuid) == null) {
            return completedDaily(new VipDailyRewardResult(VipDailyRewardCode.PLAYER_OFFLINE,"","玩家不在线"));
        }
        final long now = System.currentTimeMillis();
        final String claimDate = TimeFormats.claimDate(now,zoneId,settings.getDailyRewardResetHour());
        return CompletableFuture.supplyAsync(new java.util.function.Supplier<Boolean>() {
            @Override public Boolean get() {
                try {
                    return Boolean.valueOf(repository.claimDaily(uuid,claimDate,status.getLevel(),
                            level.getDailyRewardKey(),now));
                } catch (Exception e) {
                    throw new RuntimeException("领取每日奖励失败",e);
                }
            }
        },databaseExecutor).thenApply(new java.util.function.Function<Boolean,VipDailyRewardResult>() {
            @Override public VipDailyRewardResult apply(Boolean claimed) {
                if (!claimed.booleanValue()) {
                    return new VipDailyRewardResult(VipDailyRewardCode.ALREADY_CLAIMED,claimDate,"今天已领取");
                }
                deliverDailyReward(uuid,username,level,claimDate);
                return new VipDailyRewardResult(VipDailyRewardCode.SUCCESS,claimDate,"");
            }
        }).exceptionally(new java.util.function.Function<Throwable,VipDailyRewardResult>() {
            @Override public VipDailyRewardResult apply(Throwable throwable) {
                logger.error("领取每日奖励失败：" + uuid,throwable);
                return new VipDailyRewardResult(VipDailyRewardCode.DATABASE_ERROR,claimDate,"数据库错误");
            }
        });
    }
    private void deliverDailyReward(UUID uuid, String username, VipLevel level, String claimDate) {
        final Player player = Bukkit.getPlayer(uuid);
        if (player == null) {
            logger.warn("每日奖励已记录但玩家已离线：" + username);
            return;
        }
        final List<String> commands = level.getDailyRewardCommands();
        final List<String> rewardMessages = level.getDailyRewardMessages();
        plugin.getServer().getScheduler().runTask(plugin,new Runnable() {
            @Override public void run() {
                if (!player.isOnline()) { return; }
                for (String rawCommand : commands) {
                    String command = replacePlaceholders(rawCommand,player,level,claimDate);
                    if (command.startsWith("/")) { command = command.substring(1); }
                    try {
                        boolean dispatched = Bukkit.dispatchCommand(Bukkit.getConsoleSender(),command);
                        if (!dispatched) {
                            logger.warn("每日奖励命令返回失败：" + command);
                            player.sendMessage(messages.getWithPrefix("daily.command-failed",command));
                        }
                    } catch (RuntimeException e) {
                        logger.error("每日奖励命令异常：" + command,e);
                    }
                }
                for (String rawMessage : rewardMessages) {
                    player.sendMessage(ColorCode.translate(replacePlaceholders(rawMessage,player,level,claimDate)));
                }
                if (rewardMessages.isEmpty()) { player.sendMessage(messages.getWithPrefix("daily.delivered")); }
            }
        });
    }

    private String replacePlaceholders(String template, Player player, VipLevel level, String claimDate) {
        if (template == null) { return ""; }
        return template.replace("{player}",player.getName())
                .replace("{uuid}",player.getUniqueId().toString())
                .replace("{level}",String.valueOf(level.getLevel()))
                .replace("{display_name}",level.getDisplayName())
                .replace("{reward_key}",level.getDailyRewardKey())
                .replace("{date}",claimDate);
    }

    @Override public void syncLuckPerms(UUID uuid) {
        if (uuid == null) { return; }
        VipStatus status = getStatus(uuid);
        applyLuckPerms(uuid,groupFor(status,System.currentTimeMillis()));
    }

    private void applyLuckPerms(UUID uuid, final String group) {
        if (!settings.isLuckPermsEnabled() || luckPerms == null || !luckPerms.isAvailable() || !plugin.isEnabled()) {
            return;
        }
        plugin.getServer().getScheduler().runTask(plugin,new Runnable() {
            @Override public void run() { luckPerms.syncGroup(uuid,group,null); }
        });
    }

    private String groupFor(VipStatus status, long now) {
        if (status != null && status.isActive(now)) {
            VipLevel level = catalog.get(status.getLevel());
            if (level != null) { return level.getGroup(); }
        }
        return settings.getDefaultGroup();
    }

    private VipOperationResult applyMutation(UUID uuid, String username, List<VipGrantRecord> records) {
        long now = System.currentTimeMillis();
        CachedVip entry = new CachedVip(username,toGrants(records),now);
        cache.put(uuid,entry);
        if (Bukkit.getPlayer(uuid) != null) { syncLuckPerms(uuid); }
        return VipOperationResult.success(entry.getStatus(uuid));
    }

    private List<VipGrant> toGrants(List<VipGrantRecord> records) {
        List<VipGrant> grants = new ArrayList<VipGrant>();
        if (records != null) {
            for (VipGrantRecord record : records) {
                grants.add(new VipGrant(record.getUuid(),record.getLevel(),record.getExpiresAt(),
                        record.getSource(),record.getUpdatedAt()));
            }
        }
        return VipGrantSelection.activeSorted(grants,System.currentTimeMillis());
    }

    private VipOperationResult databaseFailure(String action, Exception e) {
        logger.error(action,e);
        return VipOperationResult.failure(VipOperationCode.DATABASE_ERROR,null,"数据库操作失败");
    }

    private CompletableFuture<VipOperationResult> invalidPlayer() {
        return completedOperation(VipOperationResult.failure(VipOperationCode.INVALID_PLAYER,null,"玩家 UUID 不能为空"));
    }

    private CompletableFuture<VipOperationResult> invalidLevel(UUID uuid) {
        return completedOperation(VipOperationResult.failure(VipOperationCode.INVALID_LEVEL,getStatus(uuid),"等级不存在"));
    }

    private CompletableFuture<VipOperationResult> invalidDuration(UUID uuid) {
        return completedOperation(VipOperationResult.failure(VipOperationCode.INVALID_DURATION,getStatus(uuid),"持续时间无效"));
    }

    private String safe(String value, String defaultValue) {
        return value == null || value.trim().isEmpty() ? defaultValue : value.trim();
    }

    private CompletableFuture<VipOperationResult> completedOperation(VipOperationResult result) {
        CompletableFuture<VipOperationResult> future = new CompletableFuture<VipOperationResult>();
        future.complete(result);
        return future;
    }

    private CompletableFuture<VipDailyRewardResult> completedDaily(VipDailyRewardResult result) {
        CompletableFuture<VipDailyRewardResult> future = new CompletableFuture<VipDailyRewardResult>();
        future.complete(result);
        return future;
    }

    private static final class CachedVip {
        private final String username;
        private final List<VipGrant> grants;
        private final long loadedAt;

        private CachedVip(String username, List<VipGrant> grants, long loadedAt) {
            this.username = username == null ? "" : username;
            this.grants = grants == null ? Collections.<VipGrant>emptyList() : grants;
            this.loadedAt = loadedAt;
        }

        private String getUsername() { return username; }
        private List<VipGrant> getGrants() { return grants; }
        private long getLoadedAt() { return loadedAt; }

        private VipStatus getStatus(UUID uuid) {
            if (grants.isEmpty()) {
                return new VipStatus(uuid,username,0,0L,loadedAt);
            }
            VipGrant current = grants.get(0);
            return new VipStatus(uuid,username,current.getLevel(),current.getExpiresAt(),current.getUpdatedAt());
        }
    }

    private static final class NamedThreadFactory implements ThreadFactory {
        private final String name;
        private int counter;
        private NamedThreadFactory(String name) { this.name = name; }
        @Override public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable,name + "-" + (++counter));
            thread.setDaemon(true);
            return thread;
        }
    }
}