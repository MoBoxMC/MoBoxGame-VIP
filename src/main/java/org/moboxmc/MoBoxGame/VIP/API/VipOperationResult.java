package org.moboxmc.MoBoxGame.VIP.API;

/**
 * VIP 写操作结果。
 */
public final class VipOperationResult {
    private final VipOperationCode code;
    private final VipStatus status;
    private final String detail;

    public VipOperationResult(VipOperationCode code, VipStatus status, String detail) {
        this.code = code;
        this.status = status;
        this.detail = detail == null ? "" : detail;
    }

    public static VipOperationResult success(VipStatus status) {
        return new VipOperationResult(VipOperationCode.SUCCESS, status, "");
    }

    public static VipOperationResult failure(VipOperationCode code, VipStatus status, String detail) {
        return new VipOperationResult(code, status, detail);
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

    public boolean isSuccess() {
        return code == VipOperationCode.SUCCESS;
    }
}