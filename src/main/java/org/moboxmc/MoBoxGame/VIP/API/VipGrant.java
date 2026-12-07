package org.moboxmc.MoBoxGame.VIP.API;

import java.util.UUID;

/**
 * 单条有效 VIP 授予记录。
 *
 * <p>同一玩家可以同时拥有多个不同等级，每条记录独立计算到期时间。</p>
 */
public final class VipGrant {
    private final UUID uuid;
    private final int level;
    private final long expiresAt;
    private final String source;
    private final long updatedAt;

    public VipGrant(UUID uuid, int level, long expiresAt, String source, long updatedAt) {
        this.uuid = uuid;
        this.level = level;
        this.expiresAt = expiresAt;
        this.source = source == null ? "" : source;
        this.updatedAt = updatedAt;
    }

    public UUID getUuid() {
        return uuid;
    }

    public int getLevel() {
        return level;
    }

    public long getExpiresAt() {
        return expiresAt;
    }

    public String getSource() {
        return source;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public boolean isActive(long now) {
        return level > 0 && expiresAt > now;
    }

    public long getRemainingMillis(long now) {
        long remaining = expiresAt - now;
        return remaining > 0L ? remaining : 0L;
    }
}