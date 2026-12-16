package org.moboxmc.MoBoxGame.VIP.Database;

import org.moboxmc.MoBoxGame.VIP.Domain.VipAccountState;

import java.io.Closeable;
import java.sql.SQLException;
import java.util.UUID;

/**
 * VIP 持久层接口。
 *
 * <p>所有余额读取与写操作都在账户行锁保护的事务中结算经过时间。失败的手动切换
 * 会整体回滚，不修改余额、当前等级或审计记录。</p>
 */
public interface VipRepository extends Closeable {
    void initialize() throws SQLException;

    VipAccountState loadAndSettle(UUID uuid, String username, long now) throws SQLException;

    VipAccountState grant(UUID uuid, String username, int level, long durationMillis,
                          long now, String source, String operator) throws SQLException;

    VipAccountState add(UUID uuid, String username, int level, long durationMillis,
                        long now, String source, String operator) throws SQLException;

    VipAccountState setRemaining(UUID uuid, String username, int level, long remainingMillis,
                                 long now, String source, String operator) throws SQLException;

    VipAccountState extend(UUID uuid, String username, long durationMillis,
                           long now, String source, String operator) throws SQLException;

    VipAccountState revoke(UUID uuid, String username,
                           long now, String source, String operator) throws SQLException;

    VipAccountState revokeLevel(UUID uuid, String username, int level,
                                long now, String source, String operator) throws SQLException;

    VipAccountState.SwitchResult switchActive(UUID uuid, String username, int targetLevel,
                                              long now, long cooldownMillis,
                                              String source, String operator) throws SQLException;

    boolean claimDaily(UUID uuid, String claimDate, int level,
                       String rewardKey, long now) throws SQLException;
}
