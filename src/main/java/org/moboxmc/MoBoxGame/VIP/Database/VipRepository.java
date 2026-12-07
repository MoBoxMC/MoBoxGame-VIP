package org.moboxmc.MoBoxGame.VIP.Database;

import java.io.Closeable;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

/**
 * VIP 持久层接口。
 */
public interface VipRepository extends Closeable {
    void initialize() throws SQLException;

    List<VipGrantRecord> loadActiveGrants(UUID uuid, String username, long now) throws SQLException;

    List<VipGrantRecord> grant(UUID uuid, String username, int level, long durationMillis,
                               long now, String source, String operator) throws SQLException;

    List<VipGrantRecord> set(UUID uuid, String username, int level, long expiresAt,
                             long now, String source, String operator) throws SQLException;

    List<VipGrantRecord> extend(UUID uuid, String username, long durationMillis,
                                long now, String source, String operator) throws SQLException;

    List<VipGrantRecord> revoke(UUID uuid, String username,
                                long now, String source, String operator) throws SQLException;

    List<VipGrantRecord> revokeLevel(UUID uuid, String username, int level,
                                     long now, String source, String operator) throws SQLException;

    boolean claimDaily(UUID uuid, String claimDate, int level,
                       String rewardKey, long now) throws SQLException;

    int synchronizeExpiredProfiles(long now) throws SQLException;
}