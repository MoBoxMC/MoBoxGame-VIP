package org.moboxmc.MoBoxGame.VIP.API;

import java.util.UUID;

/**
 * 单条 VIP 等级余额兼容快照。
 *
 * <p>API 3 的权威数据是 {@link VipStatus#getRemainingByLevel()}；本类继续供旧调用读取
 * 各等级余额。旧到期时间 getter 仅返回展示投影，不作为存储或业务判断依据。</p>
 */
public final class VipGrant {
    private final UUID uuid;
    private final int level;
    private final long remainingMillis;
    private final String source;
    private final long updatedAt;
    private final long snapshotAt;
    private final boolean active;

    public VipGrant(UUID uuid, int level, long remainingMillis, String source,
                    long updatedAt, long snapshotAt, boolean active) {
        this.uuid = uuid;
        this.level = level;
        this.remainingMillis = Math.max(0L,remainingMillis);
        this.source = source == null ? "" : source;
        this.updatedAt = updatedAt;
        this.snapshotAt = snapshotAt;
        this.active = active;
    }

    /**
     * 旧版绝对到期时间构造器兼容垫片。
     *
     * @deprecated 请使用以 remainingMillis 为核心的新构造器。
     */
    @Deprecated
    public VipGrant(UUID uuid, int level, long expiresAt, String source, long updatedAt) {
        this(uuid,level,expiresAt > updatedAt ? expiresAt - updatedAt : 0L,source,updatedAt,
                updatedAt,true);
    }

    public UUID getUuid() {
        return uuid;
    }

    public int getLevel() {
        return level;
    }

    /**
     * 快照时刻的该等级剩余时长。
     */
    public long getRemainingMillis() {
        return remainingMillis;
    }

    public String getSource() {
        return source;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    /**
     * 旧 API 兼容投影：按给定时刻返回该等级剩余时长。
     *
     * @deprecated 余额会随当前生效等级消耗，请优先读取 VipStatus。
     */
    @Deprecated
    public long getRemainingMillis(long now) {
        long remaining = remainingMillis;
        if (!active || remaining <= 0L || snapshotAt <= 0L || now <= snapshotAt) {
            return remaining;
        }
        long elapsed = now - snapshotAt;
        return elapsed >= remaining ? 0L : remaining - elapsed;
    }

    /**
     * 旧 API 兼容投影：返回快照时刻的投影到期时间。
     *
     * @deprecated 仅用于旧展示调用，不得作为存储或结算依据。
     */
    @Deprecated
    public long getExpiresAt() {
        if (level <= 0 || remainingMillis <= 0L) {
            return 0L;
        }
        if (snapshotAt > Long.MAX_VALUE - remainingMillis) {
            return Long.MAX_VALUE;
        }
        return snapshotAt + remainingMillis;
    }

    /**
     * 旧 API 兼容判断。
     *
     * @deprecated 请使用 VipStatus 与剩余时长 API。
     */
    @Deprecated
    public boolean isActive(long now) {
        return level > 0 && getRemainingMillis(now) > 0L;
    }
}
