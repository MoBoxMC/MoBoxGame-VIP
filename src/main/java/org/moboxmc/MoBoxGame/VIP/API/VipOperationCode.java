package org.moboxmc.MoBoxGame.VIP.API;

/**
 * VIP 写操作结果码。
 */
public enum VipOperationCode {
    SUCCESS,
    INVALID_PLAYER,
    INVALID_LEVEL,
    INVALID_EXPIRY,
    INVALID_DURATION,
    NOT_ACTIVE,
    DATABASE_ERROR,
    PLAYER_OFFLINE,
    SWITCH_COOLDOWN,
    TARGET_NOT_OWNED,
    ALREADY_ACTIVE
}
