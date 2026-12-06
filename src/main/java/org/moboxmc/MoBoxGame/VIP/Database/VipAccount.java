package org.moboxmc.MoBoxGame.VIP.Database;

import java.util.UUID;

/**
 * MySQL 中的 VIP 字段快照。
 */
public final class VipAccount {
    private final UUID uuid;
    private final String username;
    private final int vipLevel;
    private final long vipExpiresAt;
    private final long updatedAt;

    public VipAccount(UUID uuid, String username, int vipLevel, long vipExpiresAt, long updatedAt) {
        this.uuid = uuid;
        this.username = username == null ? "" : username;
        this.vipLevel = vipLevel;
        this.vipExpiresAt = vipExpiresAt;
        this.updatedAt = updatedAt;
    }

    public UUID getUuid() {
        return uuid;
    }

    public String getUsername() {
        return username;
    }

    public int getVipLevel() {
        return vipLevel;
    }

    public long getVipExpiresAt() {
        return vipExpiresAt;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }
}