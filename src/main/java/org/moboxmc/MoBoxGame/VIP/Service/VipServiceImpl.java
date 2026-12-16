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
import org.moboxmc.MoBoxGame.VIP.Database.VipRepository;
import org.moboxmc.MoBoxGame.VIP.Domain.VipAccountState;
import org.moboxmc.MoBoxGame.VIP.Integration.LuckPermsSync;
import org.moboxmc.MoBoxGame.VIP.MoBoxGameVIP;
import org.moboxmc.MoBoxGame.VIP.Util.TimeFormats;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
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

/**
 * VIP 业务服务与公共 API 实现。
 */
public final class VipServiceImpl implements VipApi {
    private final MoBoxGameVIP plugin;
    private final VipRepository repository;
    private final LuckPermsSync luckPerms;
    private final MessageService messages;
    private final LibLogger logger;
    private final ExecutorService databaseExecutor;
    private final ScheduledExecutorService maintenanceExecutor;
    private final ConcurrentMap<UUID,VipAccountState> cache;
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
        this.cache = new ConcurrentHashMap<UUID,VipAccountState>();
        this.refreshRunning = new AtomicBoolean(false);
    }

    public void start() {
        scheduleMaintenance();
    }

    public void reload(VipSettings newSettings, VipLevelCatalog newCatalog) {
        this.settings = newSettings;
        this.catalog = newCatalog;
        this.zoneId = TimeFormats.parseZone(newSettings.getDailyRewardTimeZone());
        if (this.luckPerms != null) {
            this.luckPerms.updateManagedGroups(newCatalog.getManagedGroups());
        }
        scheduleMaintenance();
        for (Player player : Bukkit.getOnlinePlayers()) {
            syncLuckPerms(player.getUniqueId());
        }
    }

    public void shutdown() {
        ScheduledFuture<?> task = maintenanceTask;
        if (task != null) {
            task.cancel(true);
        }
        maintenanceExecutor.shutdownNow();
        databaseExecutor.shutdownNow();
        cache.clear();
    }

    private void scheduleMaintenance() {
        ScheduledFuture<?> previous = maintenanceTask;
        if (previous != null) {
            previous.cancel(false);
        }
        long interval = settings.getExpiryCheckIntervalSeconds();
        maintenanceTask = maintenanceExecutor.scheduleWithFixedDelay(new Runnable() {
            @Override public void run() {
                refreshOnlineAndExpire();
            }
        },interval,interval,TimeUnit.SECONDS);
    }
    private void refreshOnlineAndExpire() {
        if (!refreshRunning.compareAndSet(false,true)) {
            return;
        }
        try {
            long now = System.currentTimeMillis();
            Collection<? extends Player> online = Bukkit.getOnlinePlayers();
            for (Player player : online) {
                UUID uuid = player.getUniqueId();
                VipAccountState oldState = cache.get(uuid);
                int previousActive = oldState == null ? 0 : oldState.getActiveLevel();
                long previousRemaining = oldState == null ? 0L : oldState.getRemaining(previousActive);
                long elapsed = oldState == null ? 0L : Math.max(0L,now - oldState.getLastAccountedAt());
                try {
                    VipAccountState loaded = repository.loadAndSettle(uuid,player.getName(),now);
                    cache.put(uuid,loaded);
                    VipStatus newStatus = toStatus(loaded,now);
                    boolean expiredNow = oldState != null && previousActive > 0
                            && previousRemaining > 0L && previousRemaining <= elapsed
                            && previousActive != loaded.getActiveLevel();
                    if (expiredNow) {
                        notifyExpiry(player);
                    }
                    String oldGroup = groupForLevel(previousActive);
                    String newGroup = groupFor(newStatus,now);
                    if (!oldGroup.equalsIgnoreCase(newGroup)) {
                        applyLuckPerms(uuid,newGroup);
                    }
                } catch (Exception e) {
                    logger.error("刷新在线玩家 VIP 失败：" + player.getName(),e);
                }
            }
        } finally {
            refreshRunning.set(false);
        }
    }

    private void notifyExpiry(final Player player) {
        if (!settings.isExpiryNotifyPlayer()) {
            return;
        }
        plugin.getServer().getScheduler().runTask(plugin,new Runnable() {
            @Override public void run() {
                if (player.isOnline()) {
                    player.sendMessage(messages.getWithPrefix("vip.expired"));
                }
            }
        });
    }

    private VipAccountState projectedState(UUID uuid, long now) {
        VipAccountState raw = cache.get(uuid);
        return raw == null ? null : raw.settle(now);
    }

    @Override public VipStatus getStatus(UUID uuid) {
        if (uuid == null) {
            return VipStatus.empty(null,"");
        }
        long now = System.currentTimeMillis();
        VipAccountState projected = projectedState(uuid,now);
        return projected == null ? VipStatus.empty(uuid,"") : toStatus(projected,now);
    }

    @Override public long getRemainingMillis(UUID uuid, int level) {
        if (uuid == null || level <= 0) {
            return 0L;
        }
        VipAccountState projected = projectedState(uuid,System.currentTimeMillis());
        return projected == null ? 0L : projected.getRemaining(level);
    }

    @Override public VipLevel getLevel(int level) {
        return catalog.get(level);
    }

    @Override
    @SuppressWarnings("deprecation")
    public List<VipGrant> getActiveGrants(UUID uuid) {
        if (uuid == null) {
            return Collections.emptyList();
        }
        long now = System.currentTimeMillis();
        VipAccountState projected = projectedState(uuid,now);
        if (projected == null || projected.getBalances().isEmpty()) {
            return Collections.emptyList();
        }
        List<VipGrant> grants = new ArrayList<VipGrant>();
        for (VipAccountState.Balance balance : projected.getBalances().values()) {
            grants.add(new VipGrant(uuid,balance.getLevel(),balance.getRemainingMillis(),
                    balance.getSource(),balance.getUpdatedAt(),now,
                    balance.getLevel() == projected.getActiveLevel()));
        }
        Collections.sort(grants,new Comparator<VipGrant>() {
            @Override public int compare(VipGrant left, VipGrant right) {
                int levelCompare = Integer.compare(right.getLevel(),left.getLevel());
                if (levelCompare != 0) {
                    return levelCompare;
                }
                return Long.compare(right.getRemainingMillis(),left.getRemainingMillis());
            }
        });
        return Collections.unmodifiableList(grants);
    }

    @Override
    public CompletableFuture<VipStatus> load(final UUID uuid, final String username) {
        return loadEntry(uuid,username).thenApply(new java.util.function.Function<VipAccountState,VipStatus>() {
            @Override public VipStatus apply(VipAccountState entry) {
                cache.put(uuid,entry);
                long now = System.currentTimeMillis();
                if (Bukkit.getPlayer(uuid) != null && settings.isSyncLuckPermsOnJoin()) {
                    syncLuckPerms(uuid);
                }
                return toStatus(entry.settle(now),now);
            }
        });
    }

    @Override
    @SuppressWarnings("deprecation")
    public CompletableFuture<List<VipGrant>> loadActiveGrants(final UUID uuid, final String username) {
        return load(uuid,username).thenApply(new java.util.function.Function<VipStatus,List<VipGrant>>() {
            @Override public List<VipGrant> apply(VipStatus ignored) {
                return getActiveGrants(uuid);
            }
        });
    }

    private CompletableFuture<VipAccountState> loadEntry(final UUID uuid, final String username) {
        if (uuid == null) {
            CompletableFuture<VipAccountState> failed = new CompletableFuture<VipAccountState>();
            failed.completeExceptionally(new IllegalArgumentException("玩家 UUID 不能为空"));
            return failed;
        }
        final String safeName = username == null ? "" : username;
        return CompletableFuture.supplyAsync(new java.util.function.Supplier<VipAccountState>() {
            @Override public VipAccountState get() {
                try {
                    return repository.loadAndSettle(uuid,safeName,System.currentTimeMillis());
                } catch (Exception e) {
                    throw new RuntimeException("加载 VIP 数据失败",e);
                }
            }
        },databaseExecutor);
    }

    @Override public double getMultiplier(UUID uuid) {
        long now = System.currentTimeMillis();
        VipStatus status = getStatus(uuid);
        if (!isStatusActive(status,now)) {
            return 1.0D;
        }
        VipLevel level = catalog.get(status.getActiveLevel());
        return level == null ? 1.0D : level.getMultiplier();
    }

    @Override public double applyMultiplier(UUID uuid, double baseAmount) {
        return baseAmount * getMultiplier(uuid);
    }

    @Override public boolean hasJoinFull(UUID uuid) {
        long now = System.currentTimeMillis();
        VipStatus status = getStatus(uuid);
        if (!isStatusActive(status,now)) {
            return false;
        }
        VipLevel level = catalog.get(status.getActiveLevel());
        if (level != null && level.isJoinFull()) {
            return true;
        }
        Player player = Bukkit.getPlayer(uuid);
        return player != null && player.hasPermission(settings.getJoinFullPermission());
    }

    @Override public boolean hasPriorityQueue(UUID uuid) {
        long now = System.currentTimeMillis();
        VipStatus status = getStatus(uuid);
        VipLevel level = catalog.get(status.getActiveLevel());
        return isStatusActive(status,now) && level != null && level.getQueuePriority() > 0;
    }

    @Override public int getQueuePriority(UUID uuid) {
        long now = System.currentTimeMillis();
        VipStatus status = getStatus(uuid);
        if (!isStatusActive(status,now)) {
            return 0;
        }
        VipLevel level = catalog.get(status.getActiveLevel());
        return level == null ? 0 : level.getQueuePriority();
    }

    @Override
    public CompletableFuture<VipOperationResult> set(final UUID uuid, final String username,
                                                      final int level, final long remainingMillis,
                                                      final String source, final String operator) {
        if (uuid == null) {
            return invalidPlayer();
        }
        if (level == 0) {
            return revoke(uuid,username,source,operator);
        }
        if (level < 0 || catalog.get(level) == null) {
            return invalidLevel(uuid);
        }
        if (remainingMillis < 0L) {
            return invalidDuration(uuid);
        }
        return CompletableFuture.supplyAsync(new java.util.function.Supplier<VipOperationResult>() {
            @Override public VipOperationResult get() {
                long now = System.currentTimeMillis();
                try {
                    VipAccountState updated = repository.setRemaining(uuid,username,level,
                            remainingMillis,now,safe(source,"admin"),safe(operator,"console"));
                    return applyMutation(uuid,username,updated,now);
                } catch (Exception e) {
                    return databaseFailure("设置 VIP 剩余时长失败",e);
                }
            }
        },databaseExecutor);
    }

    @Override
    public CompletableFuture<VipOperationResult> add(final UUID uuid, final String username,
                                                      final int level, final long durationMillis,
                                                      final String source, final String operator) {
        if (uuid == null) {
            return invalidPlayer();
        }
        if (catalog.get(level) == null) {
            return invalidLevel(uuid);
        }
        if (durationMillis <= 0L) {
            return invalidDuration(uuid);
        }
        return CompletableFuture.supplyAsync(new java.util.function.Supplier<VipOperationResult>() {
            @Override public VipOperationResult get() {
                long now = System.currentTimeMillis();
                try {
                    VipAccountState updated = repository.add(uuid,username,level,durationMillis,
                            now,safe(source,"admin"),safe(operator,"console"));
                    return applyMutation(uuid,username,updated,now);
                } catch (Exception e) {
                    return databaseFailure("增加 VIP 剩余时长失败",e);
                }
            }
        },databaseExecutor);
    }

    @Override
    public CompletableFuture<VipOperationResult> grant(final UUID uuid, final String username,
                                                        final int level, final long durationMillis,
                                                        final String source, final String operator) {
        if (uuid == null) {
            return invalidPlayer();
        }
        if (catalog.get(level) == null) {
            return invalidLevel(uuid);
        }
        if (durationMillis <= 0L) {
            return invalidDuration(uuid);
        }
        return CompletableFuture.supplyAsync(new java.util.function.Supplier<VipOperationResult>() {
            @Override public VipOperationResult get() {
                long now = System.currentTimeMillis();
                try {
                    VipAccountState updated = repository.grant(uuid,username,level,durationMillis,
                            now,safe(source,"admin"),safe(operator,"console"));
                    return applyMutation(uuid,username,updated,now);
                } catch (Exception e) {
                    return databaseFailure("授予 VIP 失败",e);
                }
            }
        },databaseExecutor);
    }

    @Override
    public CompletableFuture<VipOperationResult> extend(final UUID uuid, final String username,
                                                         final long durationMillis,
                                                         final String source, final String operator) {
        if (uuid == null) {
            return invalidPlayer();
        }
        if (durationMillis <= 0L) {
            return invalidDuration(uuid);
        }
        return CompletableFuture.supplyAsync(new java.util.function.Supplier<VipOperationResult>() {
            @Override public VipOperationResult get() {
                long now = System.currentTimeMillis();
                try {
                    VipAccountState updated = repository.extend(uuid,username,durationMillis,
                            now,safe(source,"admin"),safe(operator,"console"));
                    if (updated == null) {
                        return VipOperationResult.failure(VipOperationCode.NOT_ACTIVE,
                                getStatus(uuid),"当前没有有效 VIP");
                    }
                    return applyMutation(uuid,username,updated,now);
                } catch (Exception e) {
                    return databaseFailure("延长 VIP 剩余时长失败",e);
                }
            }
        },databaseExecutor);
    }

    @Override
    public CompletableFuture<VipOperationResult> revoke(final UUID uuid, final String username,
                                                         final String source, final String operator) {
        if (uuid == null) {
            return invalidPlayer();
        }
        return CompletableFuture.supplyAsync(new java.util.function.Supplier<VipOperationResult>() {
            @Override public VipOperationResult get() {
                long now = System.currentTimeMillis();
                try {
                    VipAccountState updated = repository.revoke(uuid,username,now,
                            safe(source,"admin"),safe(operator,"console"));
                    return applyMutation(uuid,username,updated,now);
                } catch (Exception e) {
                    return databaseFailure("撤销 VIP 失败",e);
                }
            }
        },databaseExecutor);
    }

    @Override
    public CompletableFuture<VipOperationResult> revokeLevel(final UUID uuid, final String username,
                                                              final int level, final String source,
                                                              final String operator) {
        if (uuid == null) {
            return invalidPlayer();
        }
        if (catalog.get(level) == null) {
            return invalidLevel(uuid);
        }
        return CompletableFuture.supplyAsync(new java.util.function.Supplier<VipOperationResult>() {
            @Override public VipOperationResult get() {
                long now = System.currentTimeMillis();
                try {
                    VipAccountState updated = repository.revokeLevel(uuid,username,level,now,
                            safe(source,"admin"),safe(operator,"console"));
                    return applyMutation(uuid,username,updated,now);
                } catch (Exception e) {
                    return databaseFailure("撤销 VIP 等级失败",e);
                }
            }
        },databaseExecutor);
    }

    @Override
    public CompletableFuture<VipOperationResult> switchActive(final UUID uuid, final String username,
                                                               final int targetLevel) {
        if (uuid == null) {
            return invalidPlayer();
        }
        if (targetLevel <= 0 || catalog.get(targetLevel) == null) {
            return invalidLevel(uuid);
        }
        final long cooldownMillis = settings.getSwitchCooldownMillis();
        return CompletableFuture.supplyAsync(new java.util.function.Supplier<VipOperationResult>() {
            @Override public VipOperationResult get() {
                long now = System.currentTimeMillis();
                try {
                    VipAccountState.SwitchResult result = repository.switchActive(uuid,username,
                            targetLevel,now,cooldownMillis,"player",safe(username,"player"));
                    if (!result.isSuccess()) {
                        return VipOperationResult.failure(result.getCode(),getStatus(uuid),
                                switchFailureDetail(result.getCode()),
                                result.getCooldownRemainingMillis(),result.getNextSwitchAt());
                    }
                    VipAccountState switched = result.getState();
                    cache.put(uuid,switched);
                    if (Bukkit.getPlayer(uuid) != null) {
                        syncLuckPerms(uuid);
                    }
                    long statusNow = System.currentTimeMillis();
                    VipStatus status = toStatus(switched.settle(statusNow),statusNow,cooldownMillis);
                    return VipOperationResult.success(status,result.getCooldownRemainingMillis(),
                            result.getNextSwitchAt());
                } catch (Exception e) {
                    return databaseFailure("切换 VIP 等级失败",e);
                }
            }
        },databaseExecutor);
    }

    @Override public CompletableFuture<VipDailyRewardResult> claimDailyReward(final UUID uuid, final String username) {
        if (!settings.isDailyRewardEnabled()) {
            return completedDaily(new VipDailyRewardResult(VipDailyRewardCode.NOT_CONFIGURED,"","每日奖励未启用"));
        }
        final long checkNow = System.currentTimeMillis();
        final VipStatus status = getStatus(uuid);
        if (!isStatusActive(status,checkNow)) {
            return completedDaily(new VipDailyRewardResult(VipDailyRewardCode.NOT_VIP,"","没有有效 VIP"));
        }
        final VipLevel level = catalog.get(status.getActiveLevel());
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
                    return Boolean.valueOf(repository.claimDaily(uuid,claimDate,status.getActiveLevel(),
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
                if (!player.isOnline()) {
                    return;
                }
                for (String rawCommand : commands) {
                    String command = replacePlaceholders(rawCommand,player,level,claimDate);
                    if (command.startsWith("/")) {
                        command = command.substring(1);
                    }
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
                if (rewardMessages.isEmpty()) {
                    player.sendMessage(messages.getWithPrefix("daily.delivered"));
                }
            }
        });
    }

    private String replacePlaceholders(String template, Player player, VipLevel level, String claimDate) {
        if (template == null) {
            return "";
        }
        return template.replace("{player}",player.getName())
                .replace("{uuid}",player.getUniqueId().toString())
                .replace("{level}",String.valueOf(level.getLevel()))
                .replace("{display_name}",level.getDisplayName())
                .replace("{reward_key}",level.getDailyRewardKey())
                .replace("{date}",claimDate);
    }

    @Override public void syncLuckPerms(UUID uuid) {
        if (uuid == null) {
            return;
        }
        VipStatus status = getStatus(uuid);
        applyLuckPerms(uuid,groupFor(status,System.currentTimeMillis()));
    }

    private void applyLuckPerms(UUID uuid, final String group) {
        if (!settings.isLuckPermsEnabled() || luckPerms == null || !luckPerms.isAvailable() || !plugin.isEnabled()) {
            return;
        }
        plugin.getServer().getScheduler().runTask(plugin,new Runnable() {
            @Override public void run() {
                luckPerms.syncGroup(uuid,group,null);
            }
        });
    }

    private String groupFor(VipStatus status, long now) {
        if (isStatusActive(status,now)) {
            return groupForLevel(status.getActiveLevel());
        }
        return settings.getDefaultGroup();
    }

    private String groupForLevel(int level) {
        if (level > 0) {
            VipLevel vipLevel = catalog.get(level);
            if (vipLevel != null) {
                return vipLevel.getGroup();
            }
        }
        return settings.getDefaultGroup();
    }

    private boolean isStatusActive(VipStatus status, long now) {
        return status != null && status.getActiveLevel() > 0
                && status.getActiveRemainingMillis(now) > 0L;
    }

    private VipStatus toStatus(VipAccountState state, long now) {
        return toStatus(state,now,settings.getSwitchCooldownMillis());
    }

    private VipStatus toStatus(VipAccountState state, long now, long cooldownMillis) {
        Map<Integer,Long> remaining = state.getRemainingByLevel();
        long nextSwitchAt = state.getNextSwitchAt(now,cooldownMillis);
        return new VipStatus(state.getUuid(),state.getUsername(),state.getActiveLevel(),remaining,
                state.getLastSwitchAt(),nextSwitchAt,state.getLastAccountedAt(),state.getUpdatedAt());
    }

    private VipOperationResult applyMutation(UUID uuid, String username, VipAccountState state, long now) {
        cache.put(uuid,state);
        if (Bukkit.getPlayer(uuid) != null) {
            syncLuckPerms(uuid);
        }
        long statusNow = Math.max(System.currentTimeMillis(),state.getLastAccountedAt());
        VipStatus status = toStatus(state.settle(statusNow),statusNow);
        return VipOperationResult.success(status);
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
        return completedOperation(VipOperationResult.failure(VipOperationCode.INVALID_DURATION,getStatus(uuid),"时长无效"));
    }

    private String switchFailureDetail(VipOperationCode code) {
        switch (code) {
            case SWITCH_COOLDOWN:
                return "切换冷却中";
            case TARGET_NOT_OWNED:
                return "目标等级没有剩余时长";
            case ALREADY_ACTIVE:
                return "目标等级已是当前生效等级";
            default:
                return "";
        }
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

    private static final class NamedThreadFactory implements ThreadFactory {
        private final String name;
        private int counter;

        private NamedThreadFactory(String name) {
            this.name = name;
        }

        @Override public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable,name + "-" + (++counter));
            thread.setDaemon(true);
            return thread;
        }
    }
}
