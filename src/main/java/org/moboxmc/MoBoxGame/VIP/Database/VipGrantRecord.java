package org.moboxmc.MoBoxGame.VIP.Database;

import java.util.UUID;

/**
 * 数据库中的单条 VIP 授予记录。
 */
public final class VipGrantRecord {
    private final UUID uuid;
    private final String username;
    private final int level;
    private final long expiresAt;
    private final String source;
    private final long updatedAt;

    public VipGrantRecord(UUID uuid, String username, int level, long expiresAt,
                          String source, long updatedAt) {
        this.uuid = uuid;
        this.username = username == null ? "" : username;
        this.level = level;
        this.expiresAt = expiresAt;
        this.source = source == null ? "" : source;
        this.updatedAt = updatedAt;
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

    public String getSource() {
        return source;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }
}