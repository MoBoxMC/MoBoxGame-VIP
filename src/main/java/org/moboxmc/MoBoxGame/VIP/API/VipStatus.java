package org.moboxmc.MoBoxGame.VIP.API;

import java.util.UUID;

/**
 * 玩家 VIP 状态快照。
 */
public final class VipStatus {
    private final UUID uuid;
    private final String username;
    private final int level;
    private final long expiresAt;
    private final long updatedAt;

    public VipStatus(UUID uuid, String username, int level, long expiresAt, long updatedAt) {
        this.uuid = uuid;
        this.username = username == null ? "" : username;
        this.level = level;
        this.expiresAt = expiresAt;
        this.updatedAt = updatedAt;
    }

    public static VipStatus empty(UUID uuid, String username) {
        return new VipStatus(uuid, username, 0, 0L, 0L);
    }

    public UUID getUuid() {
        return uuid;
    }

    public String getUsername() {
        return username;
    }

    public int getLevel() {
        return level;
    }

    public long getExpiresAt() {
        return expiresAt;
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

    public VipStatus withLevel(int newLevel, long newExpiresAt, long newUpdatedAt) {
        return new VipStatus(uuid, username, newLevel, newExpiresAt, newUpdatedAt);
    }
}