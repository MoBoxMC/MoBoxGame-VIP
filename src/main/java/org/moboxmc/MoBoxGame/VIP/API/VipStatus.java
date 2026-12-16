package org.moboxmc.MoBoxGame.VIP.API;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * VIP 余额、当前生效等级与切换冷却快照。
 *
 * <p>剩余时长均以毫秒表示；趋势上未生效等级余额冻结，只有当前生效等级随时间消耗。
 * API 3 起以 {@link #getActiveLevel()}、{@link #getRemainingByLevel()} 和
 * {@link #getActiveRemainingMillis()} 为主；旧的到期时间 getter 仅作为兼容投影。</p>
 */
public final class VipStatus {
    private final UUID uuid;
    private final String username;
    private final int activeLevel;
    private final Map<Integer,Long> remainingByLevel;
    private final long activeRemainingMillis;
    private final long lastSwitchAt;
    private final long nextSwitchAt;
    private final long lastAccountedAt;
    private final long updatedAt;

    public VipStatus(UUID uuid, String username, int activeLevel,
                     Map<Integer,Long> remainingByLevel, long lastSwitchAt,
                     long nextSwitchAt, long lastAccountedAt, long updatedAt) {
        this.uuid = uuid;
        this.username = username == null ? "" : username;
        Map<Integer,Long> copy = new TreeMap<Integer,Long>();
        if (remainingByLevel != null) {
            for (Map.Entry<Integer,Long> entry : remainingByLevel.entrySet()) {
                if (entry.getKey() != null && entry.getKey().intValue() > 0
                        && entry.getValue() != null && entry.getValue().longValue() > 0L) {
                    copy.put(entry.getKey(),entry.getValue());
                }
            }
        }
        this.remainingByLevel = Collections.unmodifiableMap(new LinkedHashMap<Integer,Long>(copy));
        this.activeLevel = this.remainingByLevel.containsKey(Integer.valueOf(activeLevel)) ? activeLevel : 0;
        Long activeRemaining = this.remainingByLevel.get(Integer.valueOf(this.activeLevel));
        this.activeRemainingMillis = activeRemaining == null ? 0L : activeRemaining.longValue();
        this.lastSwitchAt = Math.max(0L,lastSwitchAt);
        this.nextSwitchAt = Math.max(0L,nextSwitchAt);
        this.lastAccountedAt = Math.max(0L,lastAccountedAt);
        this.updatedAt = Math.max(0L,updatedAt);
    }

    /**
     * 旧版绝对到期时间构造器兼容垫片。
     *
     * @deprecated 请使用余额快照构造器；该构造器按 updatedAt 将 expiresAt 换算为剩余时长。
     */
    @Deprecated
    public VipStatus(UUID uuid, String username, int level, long expiresAt, long updatedAt) {
        this(uuid,username,level,legacyRemaining(level,expiresAt,updatedAt),0L,0L,updatedAt,updatedAt);
    }

    private static Map<Integer,Long> legacyRemaining(int level, long expiresAt, long updatedAt) {
        Map<Integer,Long> remaining = new TreeMap<Integer,Long>();
        if (level > 0 && expiresAt > updatedAt) {
            remaining.put(Integer.valueOf(level),Long.valueOf(expiresAt - updatedAt));
        }
        return remaining;
    }

    public static VipStatus empty(UUID uuid, String username) {
        return new VipStatus(uuid,username,0,Collections.<Integer,Long>emptyMap(),
                0L,0L,0L,0L);
    }
    public UUID getUuid() {
        return uuid;
    }

    public String getUsername() {
        return username;
    }

    public int getActiveLevel() {
        return activeLevel;
    }

    public Map<Integer,Long> getRemainingByLevel() {
        return remainingByLevel;
    }

    /**
     * 快照时刻当前生效等级的剩余时长。
     */
    public long getActiveRemainingMillis() {
        return activeRemainingMillis;
    }

    public long getActiveRemainingMillis(long now) {
        return getRemainingMillis(activeLevel,now);
    }

    /**
     * 获取指定等级在快照时刻的剩余时长；未持有该等级时返回 0。
     */
    public long getRemainingMillis(int level) {
        Long remaining = remainingByLevel.get(Integer.valueOf(level));
        return remaining == null ? 0L : remaining.longValue();
    }

    /**
     * 按给定时刻投影指定等级剩余时长：仅当前生效等级会继续消耗，其他等级冻结。
     */
    public long getRemainingMillis(int level, long now) {
        long remaining = getRemainingMillis(level);
        if (remaining <= 0L || level != activeLevel || updatedAt <= 0L || now <= updatedAt) {
            return remaining;
        }
        long elapsed = now - updatedAt;
        return elapsed >= remaining ? 0L : remaining - elapsed;
    }

    public long getLastSwitchAt() {
        return lastSwitchAt;
    }

    public long getNextSwitchAt() {
        return nextSwitchAt;
    }

    public long getCooldownRemainingMillis(long now) {
        if (nextSwitchAt <= 0L || now >= nextSwitchAt) {
            return 0L;
        }
        return nextSwitchAt - now;
    }

    public long getCooldownRemainingMillis() {
        return getCooldownRemainingMillis(System.currentTimeMillis());
    }

    public long getLastAccountedAt() {
        return lastAccountedAt;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    /**
     * 旧 API 兼容别名，返回当前生效等级。
     *
     * @deprecated 请使用 {@link #getActiveLevel()}
     */
    @Deprecated
    public int getLevel() {
        return activeLevel;
    }

    /**
     * 旧 API 兼容投影：返回快照时刻的当前等级投影到期时间，仅用于展示或旧调用适配。
     *
     * @deprecated 余额模型不使用绝对到期时间，请使用剩余时长 API。
     */
    @Deprecated
    public long getExpiresAt() {
        if (activeLevel <= 0 || activeRemainingMillis <= 0L) {
            return 0L;
        }
        return saturatedAdd(updatedAt,activeRemainingMillis);
    }

    /**
     * 旧 API 兼容判断：当前生效等级在给定时刻是否仍有剩余时长。
     *
     * @deprecated 请使用 {@link #getActiveLevel()} 与剩余时长 API。
     */
    @Deprecated
    public boolean isActive(long now) {
        return activeLevel > 0 && getRemainingMillis(now) > 0L;
    }

    /**
     * 旧 API 兼容投影：返回当前生效等级在给定时刻的剩余时长。
     *
     * @deprecated 请使用 {@link #getActiveRemainingMillis()} 或分等级剩余时长 API。
     */
    @Deprecated
    public long getRemainingMillis(long now) {
        return getRemainingMillis(activeLevel,now);
    }

    /**
     * 旧 API 兼容工厂。
     *
     * @deprecated 请使用主构造器创建完整余额快照。
     */
    @Deprecated
    public VipStatus withLevel(int newLevel, long newExpiresAt, long newUpdatedAt) {
        return new VipStatus(uuid,username,newLevel,newExpiresAt,newUpdatedAt);
    }

    private static long saturatedAdd(long left, long right) {
        if (right > 0L && left > Long.MAX_VALUE - right) {
            return Long.MAX_VALUE;
        }
        return left + right;
    }
}
