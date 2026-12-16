package org.moboxmc.MoBoxGame.VIP.API;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * MoBoxGame-VIP 稳定公共 API（版本 3）。
 *
 * <p>Level、Lobby 和游戏插件应通过 Bukkit ServicesManager 或
 * {@link VipApiProvider#get()} 获取本接口，不要直接访问 VIP 数据库表。</p>
 *
 * <p>VIP 以“各等级独立剩余时长 + 当前选中生效等级”为核心。时间只消耗当前生效
 * 等级，未生效等级余额冻结。状态读取使用内存缓存；写操作返回
 * {@link CompletableFuture}，回调线程由调用方自行处理。</p>
 */
public interface VipApi {
    /** API 版本。公共方法发生不兼容变更时递增。 */
    String API_VERSION = "3";

    /**
     * 插件默认等级数量。默认编号为 1-6；服务器可通过 vip.yml 自定义等级数量。
     */
    int DEFAULT_LEVEL_COUNT = 6;

    /**
     * 获取当前状态快照，包含当前生效等级、各等级剩余时长、切换冷却和更新时间。
     * 未知玩家返回空状态。
     */
    VipStatus getStatus(UUID uuid);

    /**
     * 获取指定等级当前剩余时长（毫秒）。未持有或等级无效返回 0。
     */
    long getRemainingMillis(UUID uuid, int level);

    /**
     * 获取等级定义。默认定义支持 1-6，未知或未配置等级返回 null。
     */
    VipLevel getLevel(int level);

    /**
     * 从 MySQL 加载玩家数据，按 last_accounted_at 结算经过时间并刷新缓存。
     */
    CompletableFuture<VipStatus> load(UUID uuid, String username);

    /**
     * 兼容旧 API：返回全部仍有剩余时长的等级快照，按等级从高到低排序。
     *
     * @deprecated 新调用应使用 {@link VipStatus#getRemainingByLevel()} 或
     * {@link #getRemainingMillis(UUID, int)}。
     */
    @Deprecated
    List<VipGrant> getActiveGrants(UUID uuid);

    /**
     * 兼容旧 API：加载并结算后返回全部仍有余额的等级快照。
     *
     * @deprecated 新调用应使用 {@link #load(UUID, String)}。
     */
    @Deprecated
    CompletableFuture<List<VipGrant>> loadActiveGrants(UUID uuid, String username);
    /** 当前生效 VIP 加成倍率；无有效 VIP 返回 1.0。 */
    double getMultiplier(UUID uuid);

    /** 将基础数值乘以当前生效 VIP 倍率。 */
    double applyMultiplier(UUID uuid, double baseAmount);

    /**
     * 是否拥有满房加入能力。
     *
     * <p>等级配置可直接启用该能力，也可通过 LuckPerms 的
     * moboxgame.vip.joinfull 权限节点授予。代理层仍以 LuckPerms 权限为准。</p>
     */
    boolean hasJoinFull(UUID uuid);

    /** 是否拥有 VIP 优先队列资格；无有效 VIP 返回 false。 */
    boolean hasPriorityQueue(UUID uuid);

    /** 当前生效等级的队列优先级；无有效 VIP 返回 0。 */
    int getQueuePriority(UUID uuid);

    /**
     * 将指定等级剩余时长直接设置为 remainingMillis。
     * 等级 0 等价于撤销当前生效等级；正等级传入 0 表示清空该等级余额。
     */
    CompletableFuture<VipOperationResult> set(UUID uuid, String username, int level,
                                               long remainingMillis, String source, String operator);

    /**
     * 向指定等级增加 durationMillis 剩余时长，不影响其他等级余额。
     */
    CompletableFuture<VipOperationResult> add(UUID uuid, String username, int level,
                                               long durationMillis, String source, String operator);

    /**
     * 授予指定等级时长，语义与 {@link #add(UUID, String, int, long, String, String)} 一致。
     */
    CompletableFuture<VipOperationResult> grant(UUID uuid, String username, int level,
                                                 long durationMillis, String source, String operator);

    /**
     * 向当前生效等级增加时长。无生效等级返回 NOT_ACTIVE。
     */
    CompletableFuture<VipOperationResult> extend(UUID uuid, String username,
                                                  long durationMillis, String source, String operator);

    /**
     * 撤销当前生效等级；若仍有其他余额，按仍有余量的最高等级自动重选。
     */
    CompletableFuture<VipOperationResult> revoke(UUID uuid, String username,
                                                  String source, String operator);

    /**
     * 撤销指定等级；若撤销的是当前生效等级，按仍有余量的最高等级自动重选。
     */
    CompletableFuture<VipOperationResult> revokeLevel(UUID uuid, String username, int level,
                                                       String source, String operator);

    /**
     * 手动切换当前生效等级。
     *
     * <p>目标等级必须有正剩余时长；成功会记录 last_switch_at 并触发 LuckPerms
     * 同步。冷却期内返回 SWITCH_COOLDOWN 与可展示的剩余冷却毫秒，失败不改余额、
     * 当前等级或权限组。自动选中不消耗手动切换冷却。</p>
     */
    CompletableFuture<VipOperationResult> switchActive(UUID uuid, String username, int targetLevel);

    /**
     * 领取当前生效等级的每日奖励。领取成功后奖励命令会在主线程执行。
     */
    CompletableFuture<VipDailyRewardResult> claimDailyReward(UUID uuid, String username);

    /**
     * 重新同步指定在线玩家的 LuckPerms 组。
     */
    void syncLuckPerms(UUID uuid);
}
