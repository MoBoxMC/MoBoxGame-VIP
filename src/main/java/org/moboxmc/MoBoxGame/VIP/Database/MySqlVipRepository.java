package org.moboxmc.MoBoxGame.VIP.Database;

import org.moboxmc.MoBoxGame.VIP.Config.DatabaseSettings;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * MySQL VIP 持久层实现。
 *
 * <p>mg_vip_grant 是多个等级授予的权威来源；mg_player_profile 的 VIP 字段
 * 继续保存当前最高等级镜像，供旧数据和旧消费者兼容。</p>
 */
public final class MySqlVipRepository implements VipRepository {
    private static final String ACTION_GRANT = "GRANT";
    private static final String ACTION_SET = "SET";
    private static final String ACTION_EXTEND = "EXTEND";
    private static final String ACTION_REVOKE = "REVOKE";
    private static final String ACTION_EXPIRE = "EXPIRE";
    private static final String LEGACY_SOURCE = "legacy_profile";
    private static final String MIGRATION_OPERATOR = "migration";

    private final DatabaseSettings settings;
    private final JdbcConnectionPool pool;
    private final String profileTable;
    private final String grantTable;
    private final String dailyTable;
    private final String auditTable;

    public MySqlVipRepository(DatabaseSettings settings) {
        this.settings = settings;
        this.pool = new JdbcConnectionPool(settings);
        this.profileTable = settings.getProfileTable();
        this.grantTable = settings.getGrantTable();
        this.dailyTable = settings.getDailyRewardTable();
        this.auditTable = settings.getAuditTable();
    }

    @Override
    public void initialize() throws SQLException {
        try {
            pool.loadDriver();
        } catch (ClassNotFoundException e) {
            throw new SQLException("找不到 MySQL JDBC 驱动",e);
        }
        Connection connection = pool.borrow();
        try {
            if (settings.isAutoCreateTables()) {
                createTables(connection);
            } else {
                verifyTables(connection);
            }
            migrateLegacyGrants(connection);
        } finally {
            pool.release(connection);
        }
    }

    private void createTables(Connection connection) throws SQLException {
        execute(connection,"CREATE TABLE IF NOT EXISTS `" + profileTable + "` ("
                + "`uuid` CHAR(36) NOT NULL,"
                + "`username` VARCHAR(32) NOT NULL DEFAULT '',"
                + "`points` BIGINT NOT NULL DEFAULT 0,"
                + "`level` INT NOT NULL DEFAULT 1,"
                + "`experience` BIGINT NOT NULL DEFAULT 0,"
                + "`vip_level` INT NOT NULL DEFAULT 0,"
                + "`vip_expires_at` BIGINT NOT NULL DEFAULT 0,"
                + "`created_at` BIGINT NOT NULL,"
                + "`updated_at` BIGINT NOT NULL,"
                + "PRIMARY KEY (`uuid`),"
                + "KEY `idx_vip_expires_at` (`vip_expires_at`)"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8");
        execute(connection,"CREATE TABLE IF NOT EXISTS `" + grantTable + "` ("
                + "`uuid` CHAR(36) NOT NULL,"
                + "`vip_level` INT NOT NULL,"
                + "`username` VARCHAR(32) NOT NULL DEFAULT '',"
                + "`expires_at` BIGINT NOT NULL,"
                + "`source` VARCHAR(64) NOT NULL DEFAULT '',"
                + "`operator` VARCHAR(64) NOT NULL DEFAULT '',"
                + "`created_at` BIGINT NOT NULL,"
                + "`updated_at` BIGINT NOT NULL,"
                + "PRIMARY KEY (`uuid`, `vip_level`),"
                + "KEY `idx_uuid_expires` (`uuid`, `expires_at`),"
                + "KEY `idx_grant_expires` (`expires_at`)"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8");
        execute(connection,"CREATE TABLE IF NOT EXISTS `" + dailyTable + "` ("
                + "`uuid` CHAR(36) NOT NULL,"
                + "`claim_date` CHAR(10) NOT NULL,"
                + "`vip_level` INT NOT NULL,"
                + "`reward_key` VARCHAR(64) NOT NULL DEFAULT '',"
                + "`claimed_at` BIGINT NOT NULL,"
                + "PRIMARY KEY (`uuid`, `claim_date`),"
                + "KEY `idx_claim_date` (`claim_date`)"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8");
        execute(connection,"CREATE TABLE IF NOT EXISTS `" + auditTable + "` ("
                + "`id` BIGINT NOT NULL AUTO_INCREMENT,"
                + "`uuid` CHAR(36) NOT NULL,"
                + "`username` VARCHAR(32) NOT NULL DEFAULT '',"
                + "`action` VARCHAR(32) NOT NULL,"
                + "`old_level` INT NOT NULL DEFAULT 0,"
                + "`new_level` INT NOT NULL DEFAULT 0,"
                + "`old_expires_at` BIGINT NOT NULL DEFAULT 0,"
                + "`new_expires_at` BIGINT NOT NULL DEFAULT 0,"
                + "`source` VARCHAR(64) NOT NULL DEFAULT '',"
                + "`operator` VARCHAR(64) NOT NULL DEFAULT '',"
                + "`created_at` BIGINT NOT NULL,"
                + "PRIMARY KEY (`id`),"
                + "KEY `idx_uuid_created_at` (`uuid`, `created_at`)"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8");
    }

    private void verifyTables(Connection connection) throws SQLException {
        verifyTable(connection,profileTable);
        verifyTable(connection,grantTable);
        verifyTable(connection,dailyTable);
        verifyTable(connection,auditTable);
    }

    private void verifyTable(Connection connection, String table) throws SQLException {
        PreparedStatement statement = connection.prepareStatement("SELECT 1 FROM `" + table + "` LIMIT 1");
        try {
            statement.executeQuery().close();
        } finally {
            closeQuietly(statement);
        }
    }

    private void migrateLegacyGrants(Connection connection) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO `" + grantTable + "` "
                        + "(`uuid`,`vip_level`,`username`,`expires_at`,`source`,`operator`,`created_at`,`updated_at`) "
                        + "SELECT `uuid`,`vip_level`,`username`,`vip_expires_at`,?,?,`created_at`,`updated_at` "
                        + "FROM `" + profileTable + "` WHERE `vip_level`>0 AND `vip_expires_at`>0 "
                        + "ON DUPLICATE KEY UPDATE "
                        + "`expires_at`=GREATEST(`expires_at`,VALUES(`expires_at`)),"
                        + "`username`=VALUES(`username`),"
                        + "`updated_at`=VALUES(`updated_at`)");
        try {
            statement.setString(1,LEGACY_SOURCE);
            statement.setString(2,MIGRATION_OPERATOR);
            statement.executeUpdate();
        } finally {
            closeQuietly(statement);
        }
    }

    @Override
    public List<VipGrantRecord> loadActiveGrants(UUID uuid, String username, long now) throws SQLException {
        Connection connection = pool.borrow();
        connection.setAutoCommit(false);
        try {
            ensureProfile(connection,uuid,username,now);
            updateUsername(connection,uuid,username,now);
            List<VipGrantRecord> active = selectActive(connection,uuid,now);
            syncProfileMirror(connection,uuid,now);
            connection.commit();
            return active;
        } catch (SQLException e) {
            rollbackQuietly(connection);
            throw e;
        } finally {
            restoreAutoCommit(connection);
            pool.release(connection);
        }
    }

    @Override
    public List<VipGrantRecord> grant(UUID uuid, String username, int level, long durationMillis,
                                      long now, String source, String operator) throws SQLException {
        Connection connection = pool.borrow();
        connection.setAutoCommit(false);
        try {
            ensureProfile(connection,uuid,username,now);
            updateUsername(connection,uuid,username,now);
            VipGrantRecord old = selectGrantForUpdate(connection,uuid,level);
            long insertedExpiry = safeAdd(now,durationMillis);
            upsertGrantExtend(connection,uuid,username,level,insertedExpiry,now,durationMillis,now,
                    source,operator);
            VipGrantRecord updated = selectGrantForUpdate(connection,uuid,level);
            insertAudit(connection,uuid,username,ACTION_GRANT,old,updated,source,operator,now);
            syncProfileMirror(connection,uuid,now);
            List<VipGrantRecord> active = selectActive(connection,uuid,now);
            connection.commit();
            return active;
        } catch (SQLException e) {
            rollbackQuietly(connection);
            throw e;
        } finally {
            restoreAutoCommit(connection);
            pool.release(connection);
        }
    }

    @Override
    public List<VipGrantRecord> set(UUID uuid, String username, int level, long expiresAt,
                                    long now, String source, String operator) throws SQLException {
        Connection connection = pool.borrow();
        connection.setAutoCommit(false);
        try {
            ensureProfile(connection,uuid,username,now);
            updateUsername(connection,uuid,username,now);
            VipGrantRecord old = selectGrantForUpdate(connection,uuid,level);
            upsertGrantSet(connection,uuid,username,level,expiresAt,now,source,operator);
            VipGrantRecord updated = selectGrantForUpdate(connection,uuid,level);
            insertAudit(connection,uuid,username,ACTION_SET,old,updated,source,operator,now);
            syncProfileMirror(connection,uuid,now);
            List<VipGrantRecord> active = selectActive(connection,uuid,now);
            connection.commit();
            return active;
        } catch (SQLException e) {
            rollbackQuietly(connection);
            throw e;
        } finally {
            restoreAutoCommit(connection);
            pool.release(connection);
        }
    }
    @Override
    public List<VipGrantRecord> extend(UUID uuid, String username, long durationMillis,
                                       long now, String source, String operator) throws SQLException {
        Connection connection = pool.borrow();
        connection.setAutoCommit(false);
        try {
            ensureProfile(connection,uuid,username,now);
            updateUsername(connection,uuid,username,now);
            VipGrantRecord current = selectCurrentForUpdate(connection,uuid,now);
            if (current == null) {
                connection.rollback();
                return null;
            }
            long base = Math.max(now,current.getExpiresAt());
            long newExpiry = safeAdd(base,durationMillis);
            updateGrantExpiry(connection,uuid,current.getLevel(),newExpiry,now);
            VipGrantRecord updated = new VipGrantRecord(uuid,username,current.getLevel(),
                    newExpiry,source,now);
            insertAudit(connection,uuid,username,ACTION_EXTEND,current,updated,source,operator,now);
            syncProfileMirror(connection,uuid,now);
            List<VipGrantRecord> active = selectActive(connection,uuid,now);
            connection.commit();
            return active;
        } catch (SQLException e) {
            rollbackQuietly(connection);
            throw e;
        } finally {
            restoreAutoCommit(connection);
            pool.release(connection);
        }
    }

    @Override
    public List<VipGrantRecord> revoke(UUID uuid, String username,
                                       long now, String source, String operator) throws SQLException {
        Connection connection = pool.borrow();
        connection.setAutoCommit(false);
        try {
            ensureProfile(connection,uuid,username,now);
            updateUsername(connection,uuid,username,now);
            VipGrantRecord current = selectCurrentForUpdate(connection,uuid,now);
            if (current != null) {
                deleteGrant(connection,uuid,current.getLevel());
                insertAudit(connection,uuid,username,ACTION_REVOKE,current,null,source,operator,now);
            }
            syncProfileMirror(connection,uuid,now);
            List<VipGrantRecord> active = selectActive(connection,uuid,now);
            connection.commit();
            return active;
        } catch (SQLException e) {
            rollbackQuietly(connection);
            throw e;
        } finally {
            restoreAutoCommit(connection);
            pool.release(connection);
        }
    }

    @Override
    public List<VipGrantRecord> revokeLevel(UUID uuid, String username, int level,
                                            long now, String source, String operator) throws SQLException {
        Connection connection = pool.borrow();
        connection.setAutoCommit(false);
        try {
            ensureProfile(connection,uuid,username,now);
            updateUsername(connection,uuid,username,now);
            VipGrantRecord old = selectGrantForUpdate(connection,uuid,level);
            if (old != null) {
                deleteGrant(connection,uuid,level);
                insertAudit(connection,uuid,username,ACTION_REVOKE,old,null,source,operator,now);
            }
            syncProfileMirror(connection,uuid,now);
            List<VipGrantRecord> active = selectActive(connection,uuid,now);
            connection.commit();
            return active;
        } catch (SQLException e) {
            rollbackQuietly(connection);
            throw e;
        } finally {
            restoreAutoCommit(connection);
            pool.release(connection);
        }
    }

    @Override
    public boolean claimDaily(UUID uuid, String claimDate, int level,
                              String rewardKey, long now) throws SQLException {
        Connection connection = pool.borrow();
        try {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT IGNORE INTO `" + dailyTable + "` "
                            + "(`uuid`,`claim_date`,`vip_level`,`reward_key`,`claimed_at`) VALUES (?,?,?,?,?)");
            try {
                statement.setString(1,uuid.toString());
                statement.setString(2,claimDate);
                statement.setInt(3,level);
                statement.setString(4,rewardKey);
                statement.setLong(5,now);
                return statement.executeUpdate() == 1;
            } finally {
                closeQuietly(statement);
            }
        } finally {
            pool.release(connection);
        }
    }

    @Override
    public int synchronizeExpiredProfiles(long now) throws SQLException {
        Connection connection = pool.borrow();
        connection.setAutoCommit(false);
        try {
            List<VipGrantRecord> expired = selectExpiredProfiles(connection,now);
            for (VipGrantRecord old : expired) {
                VipGrantRecord current = syncProfileMirror(connection,old.getUuid(),now);
                insertAudit(connection,old.getUuid(),old.getUsername(),ACTION_EXPIRE,old,current,
                        "system","system",now);
            }
            connection.commit();
            return expired.size();
        } catch (SQLException e) {
            rollbackQuietly(connection);
            throw e;
        } finally {
            restoreAutoCommit(connection);
            pool.release(connection);
        }
    }

    private void ensureProfile(Connection connection, UUID uuid, String username, long now)
            throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "INSERT IGNORE INTO `" + profileTable + "` "
                        + "(`uuid`,`username`,`created_at`,`updated_at`) VALUES (?,?,?,?)");
        try {
            statement.setString(1,uuid.toString());
            statement.setString(2,safeUsername(username));
            statement.setLong(3,now);
            statement.setLong(4,now);
            statement.executeUpdate();
        } finally {
            closeQuietly(statement);
        }
    }

    private void updateUsername(Connection connection, UUID uuid, String username, long now)
            throws SQLException {
        if (username == null || username.trim().isEmpty()) {
            return;
        }
        PreparedStatement statement = connection.prepareStatement(
                "UPDATE `" + profileTable + "` SET `username`=?, `updated_at`=? "
                        + "WHERE `uuid`=? AND `username`<>?");
        try {
            statement.setString(1,safeUsername(username));
            statement.setLong(2,now);
            statement.setString(3,uuid.toString());
            statement.setString(4,safeUsername(username));
            statement.executeUpdate();
        } finally {
            closeQuietly(statement);
        }
    }

    private List<VipGrantRecord> selectActive(Connection connection, UUID uuid, long now)
            throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "SELECT `username`,`vip_level`,`expires_at`,`source`,`updated_at` FROM `"
                        + grantTable + "` WHERE `uuid`=? AND `expires_at`>? "
                        + "ORDER BY `vip_level` DESC, `expires_at` DESC");
        List<VipGrantRecord> result = new ArrayList<VipGrantRecord>();
        try {
            statement.setString(1,uuid.toString());
            statement.setLong(2,now);
            ResultSet rows = statement.executeQuery();
            try {
                while (rows.next()) {
                    result.add(toRecord(uuid,rows));
                }
            } finally {
                closeQuietly(rows);
            }
        } finally {
            closeQuietly(statement);
        }
        return result;
    }

    private VipGrantRecord selectCurrentForUpdate(Connection connection, UUID uuid, long now)
            throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "SELECT `username`,`vip_level`,`expires_at`,`source`,`updated_at` FROM `"
                        + grantTable + "` WHERE `uuid`=? AND `expires_at`>? "
                        + "ORDER BY `vip_level` DESC, `expires_at` DESC LIMIT 1 FOR UPDATE");
        try {
            statement.setString(1,uuid.toString());
            statement.setLong(2,now);
            ResultSet rows = statement.executeQuery();
            try {
                return rows.next() ? toRecord(uuid,rows) : null;
            } finally {
                closeQuietly(rows);
            }
        } finally {
            closeQuietly(statement);
        }
    }

    private VipGrantRecord selectGrantForUpdate(Connection connection, UUID uuid, int level)
            throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "SELECT `username`,`vip_level`,`expires_at`,`source`,`updated_at` FROM `"
                        + grantTable + "` WHERE `uuid`=? AND `vip_level`=? FOR UPDATE");
        try {
            statement.setString(1,uuid.toString());
            statement.setInt(2,level);
            ResultSet rows = statement.executeQuery();
            try {
                return rows.next() ? toRecord(uuid,rows) : null;
            } finally {
                closeQuietly(rows);
            }
        } finally {
            closeQuietly(statement);
        }
    }

    private List<VipGrantRecord> selectExpiredProfiles(Connection connection, long now)
            throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "SELECT `uuid`,`username`,`vip_level`,`vip_expires_at`,`updated_at` FROM `"
                        + profileTable + "` WHERE `vip_level`>0 AND `vip_expires_at`>0 "
                        + "AND `vip_expires_at`<=? ORDER BY `vip_expires_at` LIMIT 500 FOR UPDATE");
        List<VipGrantRecord> result = new ArrayList<VipGrantRecord>();
        try {
            statement.setLong(1,now);
            ResultSet rows = statement.executeQuery();
            try {
                while (rows.next()) {
                    result.add(new VipGrantRecord(UUID.fromString(rows.getString("uuid")),
                            rows.getString("username"),rows.getInt("vip_level"),
                            rows.getLong("vip_expires_at"),"system",rows.getLong("updated_at")));
                }
            } finally {
                closeQuietly(rows);
            }
        } finally {
            closeQuietly(statement);
        }
        return result;
    }

    private void upsertGrantExtend(Connection connection, UUID uuid, String username, int level,
                                   long insertedExpiry, long baseTime, long durationMillis, long now,
                                   String source, String operator) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO `" + grantTable + "` "
                        + "(`uuid`,`vip_level`,`username`,`expires_at`,`source`,`operator`,`created_at`,`updated_at`) "
                        + "VALUES (?,?,?,?,?,?,?,?) "
                        + "ON DUPLICATE KEY UPDATE "
                        + "`expires_at`=GREATEST(`expires_at`,?)+?,"
                        + "`username`=?,`source`=?,`operator`=?,`updated_at`=?");
        try {
            statement.setString(1,uuid.toString());
            statement.setInt(2,level);
            statement.setString(3,safeUsername(username));
            statement.setLong(4,insertedExpiry);
            statement.setString(5,safeSource(source));
            statement.setString(6,safeSource(operator));
            statement.setLong(7,now);
            statement.setLong(8,now);
            statement.setLong(9,baseTime);
            statement.setLong(10,durationMillis);
            statement.setString(11,safeUsername(username));
            statement.setString(12,safeSource(source));
            statement.setString(13,safeSource(operator));
            statement.setLong(14,now);
            statement.executeUpdate();
        } finally {
            closeQuietly(statement);
        }
    }

    private void upsertGrantSet(Connection connection, UUID uuid, String username, int level,
                                long expiresAt, long now, String source, String operator)
            throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO `" + grantTable + "` "
                        + "(`uuid`,`vip_level`,`username`,`expires_at`,`source`,`operator`,`created_at`,`updated_at`) "
                        + "VALUES (?,?,?,?,?,?,?,?) "
                        + "ON DUPLICATE KEY UPDATE "
                        + "`expires_at`=?,`username`=?,`source`=?,`operator`=?,`updated_at`=?");
        try {
            statement.setString(1,uuid.toString());
            statement.setInt(2,level);
            statement.setString(3,safeUsername(username));
            statement.setLong(4,expiresAt);
            statement.setString(5,safeSource(source));
            statement.setString(6,safeSource(operator));
            statement.setLong(7,now);
            statement.setLong(8,now);
            statement.setLong(9,expiresAt);
            statement.setString(10,safeUsername(username));
            statement.setString(11,safeSource(source));
            statement.setString(12,safeSource(operator));
            statement.setLong(13,now);
            statement.executeUpdate();
        } finally {
            closeQuietly(statement);
        }
    }

    private void updateGrantExpiry(Connection connection, UUID uuid, int level,
                                   long expiresAt, long now) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "UPDATE `" + grantTable + "` SET `expires_at`=?, `updated_at`=? "
                        + "WHERE `uuid`=? AND `vip_level`=?");
        try {
            statement.setLong(1,expiresAt);
            statement.setLong(2,now);
            statement.setString(3,uuid.toString());
            statement.setInt(4,level);
            statement.executeUpdate();
        } finally {
            closeQuietly(statement);
        }
    }

    private void deleteGrant(Connection connection, UUID uuid, int level) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM `" + grantTable + "` WHERE `uuid`=? AND `vip_level`=?");
        try {
            statement.setString(1,uuid.toString());
            statement.setInt(2,level);
            statement.executeUpdate();
        } finally {
            closeQuietly(statement);
        }
    }

    private VipGrantRecord syncProfileMirror(Connection connection, UUID uuid, long now)
            throws SQLException {
        VipGrantRecord current = selectCurrentForUpdate(connection,uuid,now);
        PreparedStatement statement = connection.prepareStatement(
                "UPDATE `" + profileTable + "` SET `vip_level`=?, `vip_expires_at`=?, `updated_at`=? "
                        + "WHERE `uuid`=?");
        try {
            statement.setInt(1,current == null ? 0 : current.getLevel());
            statement.setLong(2,current == null ? 0L : current.getExpiresAt());
            statement.setLong(3,now);
            statement.setString(4,uuid.toString());
            statement.executeUpdate();
        } finally {
            closeQuietly(statement);
        }
        return current;
    }

    private void insertAudit(Connection connection, UUID uuid, String username, String action,
                             VipGrantRecord old, VipGrantRecord updated,
                             String source, String operator, long now) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO `" + auditTable + "` "
                        + "(`uuid`,`username`,`action`,`old_level`,`new_level`,`old_expires_at`,"
                        + "`new_expires_at`,`source`,`operator`,`created_at`) VALUES (?,?,?,?,?,?,?,?,?,?)");
        try {
            statement.setString(1,uuid.toString());
            statement.setString(2,safeUsername(username));
            statement.setString(3,action);
            statement.setInt(4,old == null ? 0 : old.getLevel());
            statement.setInt(5,updated == null ? 0 : updated.getLevel());
            statement.setLong(6,old == null ? 0L : old.getExpiresAt());
            statement.setLong(7,updated == null ? 0L : updated.getExpiresAt());
            statement.setString(8,safeSource(source));
            statement.setString(9,safeSource(operator));
            statement.setLong(10,now);
            statement.executeUpdate();
        } finally {
            closeQuietly(statement);
        }
    }

    private VipGrantRecord toRecord(UUID uuid, ResultSet row) throws SQLException {
        return new VipGrantRecord(uuid,row.getString("username"),row.getInt("vip_level"),
                row.getLong("expires_at"),row.getString("source"),row.getLong("updated_at"));
    }

    private void execute(Connection connection, String sql) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        try {
            statement.execute();
        } finally {
            closeQuietly(statement);
        }
    }

    private String safeUsername(String username) {
        if (username == null) {
            return "";
        }
        return username.length() > 32 ? username.substring(0,32) : username;
    }

    private String safeSource(String source) {
        if (source == null) {
            return "";
        }
        return source.length() > 64 ? source.substring(0,64) : source;
    }

    private long safeAdd(long left, long right) throws SQLException {
        try {
            return Math.addExact(left,right);
        } catch (ArithmeticException e) {
            throw new SQLException("VIP 到期时间溢出",e);
        }
    }

    private void rollbackQuietly(Connection connection) {
        try {
            connection.rollback();
        } catch (SQLException ignored) {
            //回滚失败不覆盖原始异常
        }
    }

    private void restoreAutoCommit(Connection connection) {
        try {
            connection.setAutoCommit(true);
        } catch (SQLException ignored) {
            //连接归还前恢复失败时，下次借用会检测 autoCommit 状态
        }
    }

    private void closeQuietly(Statement statement) {
        if (statement == null) {
            return;
        }
        try {
            statement.close();
        } catch (SQLException ignored) {
            //关闭失败不覆盖原始异常
        }
    }

    private void closeQuietly(ResultSet resultSet) {
        if (resultSet == null) {
            return;
        }
        try {
            resultSet.close();
        } catch (SQLException ignored) {
            //关闭失败不覆盖原始异常
        }
    }

    @Override
    public void close() {
        pool.close();
    }
}
