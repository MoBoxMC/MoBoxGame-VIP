package org.moboxmc.MoBoxGame.VIP.API;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * MoBoxGame-VIP 稳定公共 API。
 *
 * <p>Level、Lobby 和游戏插件应通过 Bukkit ServicesManager 或
 * {@link VipApiProvider#get()} 获取本接口，不要直接访问 VIP 数据库表。</p>
 *
 * <p>状态读取使用内存缓存，不会在主线程查询 MySQL。写操作返回
 * {@link CompletableFuture}，调用方可按自己的线程模型处理回调。</p>
 */
public interface VipApi {
    /** API 版本。公共方法发生不兼容变更时递增。 */
    String API_VERSION = "2";

    /**
     * 插件默认等级数量。默认编号为 1-6；等级 1-3 与旧版单等级/三等级数据保持兼容，
     * 等级 4-6 为新增档位。服务器可通过 vip.yml 自定义等级数量。
     */
    int DEFAULT_LEVEL_COUNT = 6;

    /**
     * 获取当前生效 VIP 状态。多个等级同时有效时返回等级最高者；同级取到期最晚者。
     * 未知玩家返回等级 0 的空状态。
     */
    VipStatus getStatus(UUID uuid);

    /**
     * 获取等级定义。默认定义支持 1-6，未知或未配置等级返回 null。
     */
    VipLevel getLevel(int level);

    /**
     * 从 MySQL 加载或刷新当前玩家状态。完成后会更新缓存，并尝试同步 LuckPerms。
     */
    CompletableFuture<VipStatus> load(UUID uuid, String username);

    /**
     * 获取全部当前有效的 VIP 授予记录，按等级从高到低、同级按到期时间从晚到早排序。
     */
    List<VipGrant> getActiveGrants(UUID uuid);

    /**
     * 从 MySQL 加载全部有效 VIP 授予记录并刷新缓存。
     */
    CompletableFuture<List<VipGrant>> loadActiveGrants(UUID uuid, String username);

    /**
     * 当前有效 VIP 加成倍率；非 VIP 返回 1.0。
     */
    double getMultiplier(UUID uuid);

    /**
     * 将基础数值乘以当前 VIP 倍率。
     */
    double applyMultiplier(UUID uuid, double baseAmount);

    /**
     * 是否拥有满房加入能力。
     *
     * <p>等级配置可直接启用该能力，也可通过 LuckPerms 的
     * moboxgame.vip.joinfull 权限节点授予。代理层仍以 LuckPerms 权限为准。</p>
     */
    boolean hasJoinFull(UUID uuid);

    /**
     * 是否拥有 VIP 优先队列资格；非有效 VIP 返回 false。
     */
    boolean hasPriorityQueue(UUID uuid);

    /**
     * 当前队列优先级，非有效 VIP 返回 0。
     */
    int getQueuePriority(UUID uuid);

    /**
     * 直接设置指定等级与到期时间。到期时间使用 Unix 毫秒时间戳。
     * 等级 0 等价于撤销当前生效等级。
     */
    CompletableFuture<VipOperationResult> set(UUID uuid, String username, int level,
                                               long expiresAt, String source, String operator);

    /**
     * 授予指定等级 VIP。同级已有记录时从当前时间与现有到期时间较晚者开始延长；
     * 不同等级互不吞并。
     */
    CompletableFuture<VipOperationResult> grant(UUID uuid, String username, int level,
                                                 long durationMillis, String source, String operator);

    /**
     * 延长当前生效等级。已过期或没有有效 VIP 返回 NOT_ACTIVE。
     */
    CompletableFuture<VipOperationResult> extend(UUID uuid, String username,
                                                  long durationMillis, String source, String operator);

    /**
     * 撤销当前生效等级；若仍有低级 VIP，会自动回退并同步 LuckPerms。
     */
    CompletableFuture<VipOperationResult> revoke(UUID uuid, String username,
                                                  String source, String operator);

    /**
     * 撤销指定等级；若撤销的是当前生效等级，会自动回退到剩余最高等级。
     */
    CompletableFuture<VipOperationResult> revokeLevel(UUID uuid, String username, int level,
                                                       String source, String operator);

    /**
     * 领取当前生效等级的每日奖励。领取成功后奖励命令会在主线程执行。
     */
    CompletableFuture<VipDailyRewardResult> claimDailyReward(UUID uuid, String username);

    /**
     * 重新同步指定在线玩家的 LuckPerms 组。
     */
    void syncLuckPerms(UUID uuid);
}