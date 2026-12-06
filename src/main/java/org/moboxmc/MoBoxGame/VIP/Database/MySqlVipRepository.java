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
 */
public final class MySqlVipRepository implements VipRepository {
    private static final String ACTION_GRANT = "GRANT";
    private static final String ACTION_SET = "SET";
    private static final String ACTION_EXTEND = "EXTEND";
    private static final String ACTION_REVOKE = "REVOKE";
    private static final String ACTION_EXPIRE = "EXPIRE";

    private final DatabaseSettings settings;
    private final JdbcConnectionPool pool;
    private final String profileTable;
    private final String dailyTable;
    private final String auditTable;

    public MySqlVipRepository(DatabaseSettings settings) {
        this.settings = settings;
        this.pool = new JdbcConnectionPool(settings);
        this.profileTable = settings.getProfileTable();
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
        } finally {
            pool.release(connection);
        }
    }

    private void createTables(Connection connection) throws SQLException {
        Statement statement = connection.createStatement();
        try {
            statement.execute("CREATE TABLE IF NOT EXISTS `" + profileTable + "` ("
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
            statement.execute("CREATE TABLE IF NOT EXISTS `" + dailyTable + "` ("
                    + "`uuid` CHAR(36) NOT NULL,"
                    + "`claim_date` CHAR(10) NOT NULL,"
                    + "`vip_level` INT NOT NULL,"
                    + "`reward_key` VARCHAR(64) NOT NULL DEFAULT '',"
                    + "`claimed_at` BIGINT NOT NULL,"
                    + "PRIMARY KEY (`uuid`, `claim_date`),"
                    + "KEY `idx_claim_date` (`claim_date`)"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8");
            statement.execute("CREATE TABLE IF NOT EXISTS `" + auditTable + "` ("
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
        } finally {
            closeQuietly(statement);
        }
    }

    private void verifyTables(Connection connection) throws SQLException {
        Statement statement = connection.createStatement();
        try {
            statement.executeQuery("SELECT 1 FROM `" + profileTable + "` LIMIT 1").close();
            statement.executeQuery("SELECT 1 FROM `" + dailyTable + "` LIMIT 1").close();
            statement.executeQuery("SELECT 1 FROM `" + auditTable + "` LIMIT 1").close();
        } finally {
            closeQuietly(statement);
        }
    }

    @Override
    public VipAccount loadOrCreate(UUID uuid, String username, long now) throws SQLException {
        Connection connection = pool.borrow();
        connection.setAutoCommit(false);
        try {
            ensureProfile(connection,uuid,username,now);
            updateUsername(connection,uuid,username,now);
            VipAccount account = selectForUpdate(connection,uuid);
            if (account.getVipLevel() > 0 && account.getVipExpiresAt() > 0L
                    && account.getVipExpiresAt() <= now) {
                updateVip(connection,uuid,0,0L,now);
                insertAudit(connection,account,ACTION_EXPIRE,0,0L,"system","system",now);
                account = new VipAccount(uuid,username,0,0L,now);
            }
            connection.commit();
            return account;
        } catch (SQLException e) {
            rollbackQuietly(connection);
            throw e;
        } finally {
            restoreAutoCommit(connection);
            pool.release(connection);
        }
    }

    @Override
    public VipAccount grant(UUID uuid, String username, int level, long durationMillis,
                            long now, String source, String operator) throws SQLException {
        long expiresAt = safeAdd(now,durationMillis);
        return updateWithAudit(uuid,username,level,expiresAt,now,ACTION_GRANT,source,operator,false);
    }

    @Override
    public VipAccount set(UUID uuid, String username, int level, long expiresAt,
                          long now, String source, String operator) throws SQLException {
        return updateWithAudit(uuid,username,level,expiresAt,now,ACTION_SET,source,operator,false);
    }

    @Override
    public VipAccount extend(UUID uuid, String username, long durationMillis,
                             long now, String source, String operator) throws SQLException {
        return updateWithAudit(uuid,username,-1,0L,now,ACTION_EXTEND,source,operator,true);
    }

    @Override
    public VipAccount revoke(UUID uuid, String username,
                             long now, String source, String operator) throws SQLException {
        return updateWithAudit(uuid,username,0,0L,now,ACTION_REVOKE,source,operator,false);
    }

    private VipAccount updateWithAudit(UUID uuid, String username, int requestedLevel,
                                       long requestedExpiresAt, long now, String action,
                                       String source, String operator, boolean extend)
            throws SQLException {
        Connection connection = pool.borrow();
        connection.setAutoCommit(false);
        try {
            ensureProfile(connection,uuid,username,now);
            updateUsername(connection,uuid,username,now);
            VipAccount old = selectForUpdate(connection,uuid);
            int newLevel;
            long newExpiresAt;
            if (extend) {
                if (old.getVipLevel() <= 0 || old.getVipExpiresAt() <= now) {
                    connection.rollback();
                    return null;
                }
                newLevel = old.getVipLevel();
                newExpiresAt = safeAdd(old.getVipExpiresAt(),requestedExpiresAt);
            } else {
                newLevel = requestedLevel;
                newExpiresAt = requestedExpiresAt;
            }
            updateVip(connection,uuid,newLevel,newExpiresAt,now);
            insertAudit(connection,old,action,newLevel,newExpiresAt,source,operator,now);
            connection.commit();
            return new VipAccount(uuid,username,newLevel,newExpiresAt,now);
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
    public int expireDue(long now) throws SQLException {
        Connection connection = pool.borrow();
        connection.setAutoCommit(false);
        try {
            List<VipAccount> due = selectDue(connection,now);
            if (due.isEmpty()) {
                connection.commit();
                return 0;
            }
            for (VipAccount account : due) {
                updateVip(connection,account.getUuid(),0,0L,now);
                insertAudit(connection,account,ACTION_EXPIRE,0,0L,"system","system",now);
            }
            connection.commit();
            return due.size();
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

    private VipAccount selectForUpdate(Connection connection, UUID uuid) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "SELECT `username`,`vip_level`,`vip_expires_at`,`updated_at` FROM `"
                        + profileTable + "` WHERE `uuid`=? FOR UPDATE");
        try {
            statement.setString(1,uuid.toString());
            ResultSet result = statement.executeQuery();
            try {
                if (!result.next()) {
                    throw new SQLException("玩家资料不存在：" + uuid);
                }
                return new VipAccount(uuid,result.getString("username"),
                        result.getInt("vip_level"),result.getLong("vip_expires_at"),
                        result.getLong("updated_at"));
            } finally {
                closeQuietly(result);
            }
        } finally {
            closeQuietly(statement);
        }
    }

    private List<VipAccount> selectDue(Connection connection, long now) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "SELECT `uuid`,`username`,`vip_level`,`vip_expires_at`,`updated_at` FROM `"
                        + profileTable + "` WHERE `vip_level`>0 AND `vip_expires_at`>0 "
                        + "AND `vip_expires_at`<=? ORDER BY `vip_expires_at` LIMIT 500 FOR UPDATE");
        List<VipAccount> result = new ArrayList<VipAccount>();
        try {
            statement.setLong(1,now);
            ResultSet rows = statement.executeQuery();
            try {
                while (rows.next()) {
                    result.add(new VipAccount(UUID.fromString(rows.getString("uuid")),
                            rows.getString("username"),rows.getInt("vip_level"),
                            rows.getLong("vip_expires_at"),rows.getLong("updated_at")));
                }
            } finally {
                closeQuietly(rows);
            }
        } finally {
            closeQuietly(statement);
        }
        return result;
    }

    private void updateVip(Connection connection, UUID uuid, int level, long expiresAt, long now)
            throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "UPDATE `" + profileTable + "` SET `vip_level`=?, `vip_expires_at`=?, `updated_at`=? "
                        + "WHERE `uuid`=?");
        try {
            statement.setInt(1,level);
            statement.setLong(2,expiresAt);
            statement.setLong(3,now);
            statement.setString(4,uuid.toString());
            statement.executeUpdate();
        } finally {
            closeQuietly(statement);
        }
    }

    private void insertAudit(Connection connection, VipAccount old, String action,
                             int newLevel, long newExpiresAt, String source, String operator,
                             long now) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO `" + auditTable + "` "
                        + "(`uuid`,`username`,`action`,`old_level`,`new_level`,`old_expires_at`,"
                        + "`new_expires_at`,`source`,`operator`,`created_at`) VALUES (?,?,?,?,?,?,?,?,?,?)");
        try {
            statement.setString(1,old.getUuid().toString());
            statement.setString(2,safeUsername(old.getUsername()));
            statement.setString(3,action);
            statement.setInt(4,old.getVipLevel());
            statement.setInt(5,newLevel);
            statement.setLong(6,old.getVipExpiresAt());
            statement.setLong(7,newExpiresAt);
            statement.setString(8,safeSource(source));
            statement.setString(9,safeSource(operator));
            statement.setLong(10,now);
            statement.executeUpdate();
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