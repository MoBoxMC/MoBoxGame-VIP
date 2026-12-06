package org.moboxmc.MoBoxGame.VIP.API;

/**
 * 每日奖励领取结果码。
 */
public enum VipDailyRewardCode {
    SUCCESS,
    NOT_VIP,
    ALREADY_CLAIMED,
    NOT_CONFIGURED,
    PLAYER_OFFLINE,
    DATABASE_ERROR
}