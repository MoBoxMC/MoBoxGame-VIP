package org.moboxmc.MoBoxGame.VIP.Database;

import org.moboxmc.MoBoxGame.VIP.Config.DatabaseSettings;
import org.moboxmc.MoBoxGame.VIP.Domain.VipAccountState;
import org.moboxmc.MoBoxGame.VIP.Domain.VipLegacyMigration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * MySQL VIP 持久层实现。
 *
 * <p>mg_vip_account 保存当前生效等级、手动切换时间和 last_accounted_at；
 * mg_vip_balance 保存各等级剩余时长。每次加载或写入都先对账户行执行
 * SELECT ... FOR UPDATE，在同一事务内按 last_accounted_at 结算经过时间并提交，
 * 因此跨服并发请求会串行化，不会对同一段时间重复扣费。</p>
 *
 * <p>旧 mg_vip_grant 与 mg_vip_audit_log 保留为迁移来源和历史；新审计写入
 * mg_vip_duration_audit。</p>
 */
public final class MySqlVipRepository implements VipRepository {
    private static final String ACTION_ADD = "ADD";
    private static final String ACTION_SET = "SET";
    private static final String ACTION_EXTEND = "EXTEND";
    private static final String ACTION_REVOKE = "REVOKE";
    private static final String ACTION_SWITCH = "SWITCH";
    private static final String ACTION_AUTO_FALLBACK = "AUTO_FALLBACK";
    private static final String ACTION_AUTO_SELECT = "AUTO_SELECT";
    private static final String LEGACY_SOURCE = "legacy_grant";
    private static final String MIGRATION_OPERATOR = "migration";

    private final DatabaseSettings settings;
    private final JdbcConnectionPool pool;
    private final String profileTable;
    private final String legacyGrantTable;
    private final String dailyTable;
    private final String legacyAuditTable;
    private final String accountTable;
    private final String balanceTable;
    private final String durationAuditTable;

    public MySqlVipRepository(DatabaseSettings settings) {
        this.settings = settings;
        this.pool = new JdbcConnectionPool(settings);
        this.profileTable = settings.getProfileTable();
        this.legacyGrantTable = settings.getGrantTable();
        this.dailyTable = settings.getDailyRewardTable();
        this.legacyAuditTable = settings.getAuditTable();
        this.accountTable = settings.getAccountTable();
        this.balanceTable = settings.getBalanceTable();
        this.durationAuditTable = settings.getDurationAuditTable();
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
            migrateLegacyData(connection,System.currentTimeMillis());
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
        execute(connection,"CREATE TABLE IF NOT EXISTS `" + legacyGrantTable + "` ("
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
        execute(connection,"CREATE TABLE IF NOT EXISTS `" + legacyAuditTable + "` ("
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
        execute(connection,"CREATE TABLE IF NOT EXISTS `" + accountTable + "` ("
                + "`uuid` CHAR(36) NOT NULL,"
                + "`username` VARCHAR(32) NOT NULL DEFAULT '',"
                + "`active_level` INT NOT NULL DEFAULT 0,"
                + "`last_switch_at` BIGINT NOT NULL DEFAULT 0,"
                + "`last_accounted_at` BIGINT NOT NULL DEFAULT 0,"
                + "`created_at` BIGINT NOT NULL,"
                + "`updated_at` BIGINT NOT NULL,"
                + "PRIMARY KEY (`uuid`),"
                + "KEY `idx_active_level` (`active_level`)"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8");
        execute(connection,"CREATE TABLE IF NOT EXISTS `" + balanceTable + "` ("
                + "`uuid` CHAR(36) NOT NULL,"
                + "`vip_level` INT NOT NULL,"
                + "`remaining_millis` BIGINT NOT NULL DEFAULT 0,"
                + "`source` VARCHAR(64) NOT NULL DEFAULT '',"
                + "`operator` VARCHAR(64) NOT NULL DEFAULT '',"
                + "`updated_at` BIGINT NOT NULL,"
                + "PRIMARY KEY (`uuid`, `vip_level`),"
                + "KEY `idx_balance_remaining` (`remaining_millis`)"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8");
        execute(connection,"CREATE TABLE IF NOT EXISTS `" + durationAuditTable + "` ("
                + "`id` BIGINT NOT NULL AUTO_INCREMENT,"
                + "`uuid` CHAR(36) NOT NULL,"
                + "`username` VARCHAR(32) NOT NULL DEFAULT '',"
                + "`action` VARCHAR(32) NOT NULL,"
                + "`vip_level` INT NOT NULL DEFAULT 0,"
                + "`old_remaining_millis` BIGINT NOT NULL DEFAULT 0,"
                + "`new_remaining_millis` BIGINT NOT NULL DEFAULT 0,"
                + "`old_active_level` INT NOT NULL DEFAULT 0,"
                + "`new_active_level` INT NOT NULL DEFAULT 0,"
                + "`source` VARCHAR(64) NOT NULL DEFAULT '',"
                + "`operator` VARCHAR(64) NOT NULL DEFAULT '',"
                + "`created_at` BIGINT NOT NULL,"
                + "PRIMARY KEY (`id`),"
                + "KEY `idx_duration_uuid_created` (`uuid`, `created_at`)"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8");
    }

    private void verifyTables(Connection connection) throws SQLException {
        verifyTable(connection,profileTable);
        verifyTable(connection,legacyGrantTable);
        verifyTable(connection,dailyTable);
        verifyTable(connection,legacyAuditTable);
        verifyTable(connection,accountTable);
        verifyTable(connection,balanceTable);
        verifyTable(connection,durationAuditTable);
    }

    private void verifyTable(Connection connection, String table) throws SQLException {
        PreparedStatement statement = connection.prepareStatement("SELECT 1 FROM `" + table + "` LIMIT 1");
        try {
            statement.executeQuery().close();
        } finally {
            closeQuietly(statement);
        }
    }

    private void migrateLegacyData(Connection connection, long now) throws SQLException {
        connection.setAutoCommit(false);
        try {
            migrateLegacyProfilesToGrants(connection);
            migrateLegacyGrantsToBalances(connection,now);
            connection.commit();
        } catch (SQLException e) {
            rollbackQuietly(connection);
            throw e;
        } catch (RuntimeException e) {
            rollbackQuietly(connection);
            throw e;
        } finally {
            restoreAutoCommit(connection);
        }
    }

    private void migrateLegacyProfilesToGrants(Connection connection) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO `" + legacyGrantTable + "` "
                        + "(`uuid`,`vip_level`,`username`,`expires_at`,`source`,`operator`,`created_at`,`updated_at`) "
                        + "SELECT p.`uuid`,p.`vip_level`,p.`username`,p.`vip_expires_at`,?,?,p.`created_at`,p.`updated_at` "
                        + "FROM `" + profileTable + "` p WHERE p.`vip_level`>0 AND NOT EXISTS (SELECT 1 FROM `" + accountTable + "` a WHERE a.`uuid`=p.`uuid`) "
                        + "ON DUPLICATE KEY UPDATE "
                        + "`expires_at`=GREATEST(`expires_at`,VALUES(`expires_at`)),"
                        + "`username`=VALUES(`username`),`updated_at`=VALUES(`updated_at`)");
        try {
            statement.setString(1,LEGACY_SOURCE);
            statement.setString(2,MIGRATION_OPERATOR);
            statement.executeUpdate();
        } finally {
            closeQuietly(statement);
        }
    }

    private void migrateLegacyGrantsToBalances(Connection connection, long now) throws SQLException {
        Set<UUID> existingAccounts = selectAccountIds(connection);
        Map<UUID,VipLegacyMigration.PlayerLegacyData> legacyData = selectLegacyData(connection,now);
        Map<UUID,VipAccountState> planned = VipLegacyMigration.plan(existingAccounts,legacyData,now);
        for (Map.Entry<UUID,VipAccountState> entry : planned.entrySet()) {
            VipAccountState state = entry.getValue();
            if (!insertAccountIfAbsent(connection,state,now)) {
                continue;
            }
            persistBalances(connection,state);
            ensureProfile(connection,state.getUuid(),state.getUsername(),now);
            syncProfileMirror(connection,state,now);
        }
    }

    private Set<UUID> selectAccountIds(Connection connection) throws SQLException {
        Set<UUID> result = new HashSet<UUID>();
        PreparedStatement statement = connection.prepareStatement(
                "SELECT `uuid` FROM `" + accountTable + "`");
        try {
            ResultSet rows = statement.executeQuery();
            try {
                while (rows.next()) {
                    try {
                        result.add(UUID.fromString(rows.getString("uuid")));
                    } catch (IllegalArgumentException ignored) {
                        //损坏的历史 UUID 不进入迁移集合
                    }
                }
            } finally {
                closeQuietly(rows);
            }
        } finally {
            closeQuietly(statement);
        }
        return result;
    }

    private Map<UUID,VipLegacyMigration.PlayerLegacyData> selectLegacyData(Connection connection, long now)
            throws SQLException {
        Map<UUID,VipLegacyMigration.PlayerLegacyData> result =
                new LinkedHashMap<UUID,VipLegacyMigration.PlayerLegacyData>();
        PreparedStatement statement = connection.prepareStatement(
                "SELECT g.`uuid`,g.`vip_level`,g.`expires_at`,"
                        + "COALESCE(NULLIF(p.`username`,''),g.`username`) AS `username` "
                        + "FROM `" + legacyGrantTable + "` g "
                        + "LEFT JOIN `" + profileTable + "` p ON p.`uuid`=g.`uuid` "
                        + "WHERE g.`expires_at`>? ORDER BY g.`uuid`,g.`vip_level`");
        try {
            statement.setLong(1,now);
            ResultSet rows = statement.executeQuery();
            try {
                while (rows.next()) {
                    UUID uuid;
                    try {
                        uuid = UUID.fromString(rows.getString("uuid"));
                    } catch (IllegalArgumentException ignored) {
                        continue;
                    }
                    VipLegacyMigration.PlayerLegacyData data = result.get(uuid);
                    if (data == null) {
                        data = new VipLegacyMigration.PlayerLegacyData();
                        result.put(uuid,data);
                    }
                    data.addGrant(rows.getInt("vip_level"),rows.getLong("expires_at"),
                            rows.getString("username"));
                }
            } finally {
                closeQuietly(rows);
            }
        } finally {
            closeQuietly(statement);
        }
        return result;
    }

    private boolean insertAccountIfAbsent(Connection connection, VipAccountState state, long now)
            throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "INSERT IGNORE INTO `" + accountTable + "` "
                        + "(`uuid`,`username`,`active_level`,`last_switch_at`,`last_accounted_at`,"
                        + "`created_at`,`updated_at`) VALUES (?,?,?,?,?,?,?)");
        try {
            statement.setString(1,state.getUuid().toString());
            statement.setString(2,safeUsername(state.getUsername()));
            statement.setInt(3,state.getActiveLevel());
            statement.setLong(4,state.getLastSwitchAt());
            statement.setLong(5,now);
            statement.setLong(6,now);
            statement.setLong(7,now);
            return statement.executeUpdate() == 1;
        } finally {
            closeQuietly(statement);
        }
    }

    @Override
    public VipAccountState loadAndSettle(UUID uuid, String username, long now) throws SQLException {
        Connection connection = pool.borrow();
        connection.setAutoCommit(false);
        try {
            ensureProfile(connection,uuid,username,now);
            VipAccountState before = loadStateForUpdate(connection,uuid,username,now);
            VipAccountState settled = before.settle(now);
            persistState(connection,settled);
            recordAutomaticTransitionAudit(connection,before,settled,now);
            syncProfileMirror(connection,settled,now);
            connection.commit();
            return settled;
        } catch (SQLException e) {
            rollbackQuietly(connection);
            throw e;
        } catch (RuntimeException e) {
            rollbackQuietly(connection);
            throw e;
        } finally {
            restoreAutoCommit(connection);
            pool.release(connection);
        }
    }

    @Override
    public VipAccountState grant(UUID uuid, String username, int level, long durationMillis,
                                 long now, String source, String operator) throws SQLException {
        return mutate(uuid,username,level,durationMillis,now,source,operator,Mutation.GRANT);
    }

    @Override
    public VipAccountState add(UUID uuid, String username, int level, long durationMillis,
                               long now, String source, String operator) throws SQLException {
        return mutate(uuid,username,level,durationMillis,now,source,operator,Mutation.ADD);
    }

    @Override
    public VipAccountState setRemaining(UUID uuid, String username, int level, long remainingMillis,
                                        long now, String source, String operator) throws SQLException {
        return mutate(uuid,username,level,remainingMillis,now,source,operator,Mutation.SET);
    }

    @Override
    public VipAccountState extend(UUID uuid, String username, long durationMillis,
                                  long now, String source, String operator) throws SQLException {
        return mutate(uuid,username,0,durationMillis,now,source,operator,Mutation.EXTEND);
    }

    @Override
    public VipAccountState revoke(UUID uuid, String username,
                                  long now, String source, String operator) throws SQLException {
        return mutate(uuid,username,0,0L,now,source,operator,Mutation.REVOKE);
    }

    @Override
    public VipAccountState revokeLevel(UUID uuid, String username, int level,
                                       long now, String source, String operator) throws SQLException {
        return mutate(uuid,username,level,0L,now,source,operator,Mutation.REVOKE_LEVEL);
    }

    private VipAccountState mutate(UUID uuid, String username, int level, long amount, long now,
                                   String source, String operator, Mutation mutation) throws SQLException {
        Connection connection = pool.borrow();
        connection.setAutoCommit(false);
        try {
            ensureProfile(connection,uuid,username,now);
            VipAccountState before = loadStateForUpdate(connection,uuid,username,now);
            VipAccountState settled = before.settle(now);
            VipAccountState updated;
            int auditLevel = level;
            long oldRemaining;
            long newRemaining;
            String action;
            switch (mutation) {
                case GRANT:
                case ADD:
                    oldRemaining = settled.getRemaining(level);
                    updated = settled.grant(level,amount,now,source,operator);
                    newRemaining = updated.getRemaining(level);
                    action = ACTION_ADD;
                    break;
                case SET:
                    oldRemaining = settled.getRemaining(level);
                    updated = settled.setRemaining(level,amount,now,source,operator);
                    newRemaining = updated.getRemaining(level);
                    action = ACTION_SET;
                    break;
                case EXTEND:
                    auditLevel = settled.getActiveLevel();
                    if (auditLevel <= 0) {
                        rollbackQuietly(connection);
                        return null;
                    }
                    oldRemaining = settled.getRemaining(auditLevel);
                    updated = settled.extend(amount,now,source,operator);
                    newRemaining = updated.getRemaining(auditLevel);
                    action = ACTION_EXTEND;
                    break;
                case REVOKE:
                    auditLevel = settled.getActiveLevel();
                    oldRemaining = settled.getRemaining(auditLevel);
                    updated = settled.revoke(now,source,operator);
                    newRemaining = updated.getRemaining(auditLevel);
                    action = auditLevel > 0 ? ACTION_REVOKE : null;
                    break;
                case REVOKE_LEVEL:
                    oldRemaining = settled.getRemaining(level);
                    updated = settled.revokeLevel(level,now,source,operator);
                    newRemaining = updated.getRemaining(level);
                    action = oldRemaining > 0L ? ACTION_REVOKE : null;
                    break;
                default:
                    throw new IllegalStateException("未知 VIP 写操作类型：" + mutation);
            }
            if (action != null) {
                insertDurationAudit(connection,settled.getUuid(),updated.getUsername(),action,
                        auditLevel,oldRemaining,newRemaining,settled.getActiveLevel(),
                        updated.getActiveLevel(),source,operator,now);
            }
            persistState(connection,updated);
            syncProfileMirror(connection,updated,now);
            connection.commit();
            return updated;
        } catch (SQLException e) {
            rollbackQuietly(connection);
            throw e;
        } catch (RuntimeException e) {
            rollbackQuietly(connection);
            throw e;
        } finally {
            restoreAutoCommit(connection);
            pool.release(connection);
        }
    }

    @Override
    public VipAccountState.SwitchResult switchActive(UUID uuid, String username, int targetLevel,
                                                     long now, long cooldownMillis,
                                                     String source, String operator) throws SQLException {
        Connection connection = pool.borrow();
        connection.setAutoCommit(false);
        try {
            ensureProfile(connection,uuid,username,now);
            VipAccountState before = loadStateForUpdate(connection,uuid,username,now);
            VipAccountState settled = before.settle(now);
            VipAccountState.SwitchResult result = settled.switchActive(targetLevel,now,cooldownMillis);
            if (!result.isSuccess()) {
                rollbackQuietly(connection);
                return result;
            }
            VipAccountState updated = result.getState();
            long remaining = updated.getRemaining(targetLevel);
            insertDurationAudit(connection,uuid,updated.getUsername(),ACTION_SWITCH,targetLevel,
                    remaining,remaining,settled.getActiveLevel(),updated.getActiveLevel(),
                    source,operator,now);
            persistState(connection,updated);
            syncProfileMirror(connection,updated,now);
            connection.commit();
            return result;
        } catch (SQLException e) {
            rollbackQuietly(connection);
            throw e;
        } catch (RuntimeException e) {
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

    private VipAccountState loadStateForUpdate(Connection connection, UUID uuid, String username,
                                                long now) throws SQLException {
        String safeName = safeUsername(username);
        PreparedStatement insert = connection.prepareStatement(
                "INSERT IGNORE INTO `" + accountTable + "` "
                        + "(`uuid`,`username`,`active_level`,`last_switch_at`,`last_accounted_at`,"
                        + "`created_at`,`updated_at`) VALUES (?,?,0,0,?,?,?)");
        try {
            insert.setString(1,uuid.toString());
            insert.setString(2,safeName);
            insert.setLong(3,now);
            insert.setLong(4,now);
            insert.setLong(5,now);
            insert.executeUpdate();
        } finally {
            closeQuietly(insert);
        }

        String storedName = safeName;
        int activeLevel = 0;
        long lastSwitchAt = 0L;
        long lastAccountedAt = now;
        long updatedAt = now;
        PreparedStatement account = connection.prepareStatement(
                "SELECT `username`,`active_level`,`last_switch_at`,`last_accounted_at`,`updated_at` "
                        + "FROM `" + accountTable + "` WHERE `uuid`=? FOR UPDATE");
        try {
            account.setString(1,uuid.toString());
            ResultSet rows = account.executeQuery();
            try {
                if (rows.next()) {
                    String rowName = rows.getString("username");
                    if (safeName.isEmpty()) {
                        storedName = rowName == null ? "" : rowName;
                    }
                    activeLevel = rows.getInt("active_level");
                    lastSwitchAt = rows.getLong("last_switch_at");
                    lastAccountedAt = rows.getLong("last_accounted_at");
                    updatedAt = rows.getLong("updated_at");
                }
            } finally {
                closeQuietly(rows);
            }
        } finally {
            closeQuietly(account);
        }

        Map<Integer,VipAccountState.Balance> balances = new TreeMap<Integer,VipAccountState.Balance>();
        PreparedStatement balance = connection.prepareStatement(
                "SELECT `vip_level`,`remaining_millis`,`source`,`operator`,`updated_at` FROM `"
                        + balanceTable + "` WHERE `uuid`=? AND `remaining_millis`>0 "
                        + "ORDER BY `vip_level` FOR UPDATE");
        try {
            balance.setString(1,uuid.toString());
            ResultSet rows = balance.executeQuery();
            try {
                while (rows.next()) {
                    int level = rows.getInt("vip_level");
                    balances.put(Integer.valueOf(level),new VipAccountState.Balance(level,
                            rows.getLong("remaining_millis"),rows.getString("source"),
                            rows.getString("operator"),rows.getLong("updated_at")));
                }
            } finally {
                closeQuietly(rows);
            }
        } finally {
            closeQuietly(balance);
        }
        return new VipAccountState(uuid,storedName,activeLevel,balances,lastSwitchAt,
                lastAccountedAt,updatedAt);
    }

    private void persistState(Connection connection, VipAccountState state) throws SQLException {
        persistBalances(connection,state);
        PreparedStatement statement = connection.prepareStatement(
                "UPDATE `" + accountTable + "` SET `username`=?,`active_level`=?,`last_switch_at`=?,"
                        + "`last_accounted_at`=?,`updated_at`=? WHERE `uuid`=?");
        try {
            statement.setString(1,safeUsername(state.getUsername()));
            statement.setInt(2,state.getActiveLevel());
            statement.setLong(3,state.getLastSwitchAt());
            statement.setLong(4,state.getLastAccountedAt());
            statement.setLong(5,Math.max(state.getUpdatedAt(),state.getLastAccountedAt()));
            statement.setString(6,state.getUuid().toString());
            statement.executeUpdate();
        } finally {
            closeQuietly(statement);
        }
    }

    private void persistBalances(Connection connection, VipAccountState state) throws SQLException {
        PreparedStatement delete = connection.prepareStatement(
                "DELETE FROM `" + balanceTable + "` WHERE `uuid`=?");
        try {
            delete.setString(1,state.getUuid().toString());
            delete.executeUpdate();
        } finally {
            closeQuietly(delete);
        }
        PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO `" + balanceTable + "` "
                        + "(`uuid`,`vip_level`,`remaining_millis`,`source`,`operator`,`updated_at`) "
                        + "VALUES (?,?,?,?,?,?)");
        try {
            for (VipAccountState.Balance balance : state.getBalances().values()) {
                insert.setString(1,state.getUuid().toString());
                insert.setInt(2,balance.getLevel());
                insert.setLong(3,balance.getRemainingMillis());
                insert.setString(4,safeSource(balance.getSource()));
                insert.setString(5,safeSource(balance.getOperator()));
                insert.setLong(6,balance.getUpdatedAt());
                insert.addBatch();
            }
            insert.executeBatch();
        } finally {
            closeQuietly(insert);
        }
    }

    private void syncProfileMirror(Connection connection, VipAccountState state, long now)
            throws SQLException {
        long activeRemaining = state.getRemaining(state.getActiveLevel());
        long expiresAt = state.getActiveLevel() > 0 && activeRemaining > 0L
                ? safeAdd(state.getLastAccountedAt(),activeRemaining) : 0L;
        PreparedStatement statement = connection.prepareStatement(
                "UPDATE `" + profileTable + "` SET `vip_level`=?,`vip_expires_at`=?,`updated_at`=? "
                        + "WHERE `uuid`=?");
        try {
            statement.setInt(1,state.getActiveLevel());
            statement.setLong(2,expiresAt);
            statement.setLong(3,Math.max(now,state.getLastAccountedAt()));
            statement.setString(4,state.getUuid().toString());
            statement.executeUpdate();
        } finally {
            closeQuietly(statement);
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
        if (username != null && !username.trim().isEmpty()) {
            PreparedStatement update = connection.prepareStatement(
                    "UPDATE `" + profileTable + "` SET `username`=?,`updated_at`=? "
                            + "WHERE `uuid`=? AND `username`<>?");
            try {
                update.setString(1,safeUsername(username));
                update.setLong(2,now);
                update.setString(3,uuid.toString());
                update.setString(4,safeUsername(username));
                update.executeUpdate();
            } finally {
                closeQuietly(update);
            }
        }
    }

    private void recordAutomaticTransitionAudit(Connection connection, VipAccountState before,
                                                 VipAccountState after, long now) throws SQLException {
        int oldActive = before.getActiveLevel();
        int newActive = after.getActiveLevel();
        if (oldActive > 0 && oldActive != newActive && before.getRemaining(oldActive) > 0L) {
            insertDurationAudit(connection,before.getUuid(),after.getUsername(),
                    ACTION_AUTO_FALLBACK,oldActive,before.getRemaining(oldActive),
                    after.getRemaining(newActive),oldActive,newActive,"system","system",now);
            return;
        }
        if (oldActive <= 0 && newActive > 0 && !before.getBalances().isEmpty()) {
            insertDurationAudit(connection,before.getUuid(),after.getUsername(),
                    ACTION_AUTO_SELECT,newActive,0L,after.getRemaining(newActive),
                    0,newActive,"system","system",now);
        }
    }

    private void insertDurationAudit(Connection connection, UUID uuid, String username,
                                     String action, int level, long oldRemaining, long newRemaining,
                                     int oldActiveLevel, int newActiveLevel, String source,
                                     String operator, long now) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO `" + durationAuditTable + "` "
                        + "(`uuid`,`username`,`action`,`vip_level`,`old_remaining_millis`,"
                        + "`new_remaining_millis`,`old_active_level`,`new_active_level`,"
                        + "`source`,`operator`,`created_at`) VALUES (?,?,?,?,?,?,?,?,?,?,?)");
        try {
            statement.setString(1,uuid.toString());
            statement.setString(2,safeUsername(username));
            statement.setString(3,action);
            statement.setInt(4,level);
            statement.setLong(5,Math.max(0L,oldRemaining));
            statement.setLong(6,Math.max(0L,newRemaining));
            statement.setInt(7,oldActiveLevel);
            statement.setInt(8,newActiveLevel);
            statement.setString(9,safeSource(source));
            statement.setString(10,safeSource(operator));
            statement.setLong(11,now);
            statement.executeUpdate();
        } finally {
            closeQuietly(statement);
        }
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
        String trimmed = username.trim();
        return trimmed.length() > 32 ? trimmed.substring(0,32) : trimmed;
    }

    private String safeSource(String source) {
        if (source == null) {
            return "";
        }
        String trimmed = source.trim();
        return trimmed.length() > 64 ? trimmed.substring(0,64) : trimmed;
    }

    private long safeAdd(long left, long right) throws SQLException {
        try {
            return Math.addExact(left,right);
        } catch (ArithmeticException e) {
            throw new SQLException("VIP 兼容到期时间投影溢出",e);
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

    private enum Mutation {
        GRANT,
        ADD,
        SET,
        EXTEND,
        REVOKE,
        REVOKE_LEVEL
    }
}
