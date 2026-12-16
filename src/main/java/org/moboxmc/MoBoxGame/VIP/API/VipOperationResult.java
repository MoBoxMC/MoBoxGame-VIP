package org.moboxmc.MoBoxGame.VIP.API;

/**
 * VIP 写操作结果。
 */
public final class VipOperationResult {
    private final VipOperationCode code;
    private final VipStatus status;
    private final String detail;
    private final long cooldownRemainingMillis;
    private final long nextSwitchAt;

    public VipOperationResult(VipOperationCode code, VipStatus status, String detail) {
        this(code,status,detail,0L,0L);
    }

    public VipOperationResult(VipOperationCode code, VipStatus status, String detail,
                              long cooldownRemainingMillis, long nextSwitchAt) {
        this.code = code;
        this.status = status;
        this.detail = detail == null ? "" : detail;
        this.cooldownRemainingMillis = Math.max(0L,cooldownRemainingMillis);
        this.nextSwitchAt = Math.max(0L,nextSwitchAt);
    }

    public static VipOperationResult success(VipStatus status) {
        return new VipOperationResult(VipOperationCode.SUCCESS,status,"");
    }

    public static VipOperationResult success(VipStatus status, long cooldownRemainingMillis,
                                             long nextSwitchAt) {
        return new VipOperationResult(VipOperationCode.SUCCESS,status,"",
                cooldownRemainingMillis,nextSwitchAt);
    }

    public static VipOperationResult failure(VipOperationCode code, VipStatus status, String detail) {
        return new VipOperationResult(code,status,detail);
    }

    public static VipOperationResult failure(VipOperationCode code, VipStatus status, String detail,
                                             long cooldownRemainingMillis, long nextSwitchAt) {
        return new VipOperationResult(code,status,detail,cooldownRemainingMillis,nextSwitchAt);
    }

    public VipOperationCode getCode() {
        return code;
    }

    public VipStatus getStatus() {
        return status;
    }

    public String getDetail() {
        return detail;
    }

    public long getCooldownRemainingMillis() {
        return cooldownRemainingMillis;
    }

    public long getNextSwitchAt() {
        return nextSwitchAt;
    }

    public boolean isSuccess() {
        return code == VipOperationCode.SUCCESS;
    }
}
