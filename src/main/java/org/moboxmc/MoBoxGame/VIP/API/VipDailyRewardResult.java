package org.moboxmc.MoBoxGame.VIP.API;

/**
 * 每日奖励领取结果。
 */
public final class VipDailyRewardResult {
    private final VipDailyRewardCode code;
    private final String claimDate;
    private final String detail;

    public VipDailyRewardResult(VipDailyRewardCode code, String claimDate, String detail) {
        this.code = code;
        this.claimDate = claimDate == null ? "" : claimDate;
        this.detail = detail == null ? "" : detail;
    }

    public VipDailyRewardCode getCode() {
        return code;
    }

    public String getClaimDate() {
        return claimDate;
    }

    public String getDetail() {
        return detail;
    }

    public boolean isSuccess() {
        return code == VipDailyRewardCode.SUCCESS;
    }
}