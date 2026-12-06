package org.moboxmc.MoBoxGame.VIP.Database;

import java.io.Closeable;
import java.sql.SQLException;
import java.util.UUID;

/**
 * VIP 持久层接口。
 */
public interface VipRepository extends Closeable {
    void initialize() throws SQLException;

    VipAccount loadOrCreate(UUID uuid, String username, long now) throws SQLException;

    VipAccount grant(UUID uuid, String username, int level, long durationMillis,
                     long now, String source, String operator) throws SQLException;

    VipAccount set(UUID uuid, String username, int level, long expiresAt,
                   long now, String source, String operator) throws SQLException;

    VipAccount extend(UUID uuid, String username, long durationMillis,
                      long now, String source, String operator) throws SQLException;

    VipAccount revoke(UUID uuid, String username,
                      long now, String source, String operator) throws SQLException;

    boolean claimDaily(UUID uuid, String claimDate, int level,
                       String rewardKey, long now) throws SQLException;

    int expireDue(long now) throws SQLException;
}