package org.moboxmc.MoBoxGame.VIP;

/**
 * MoBoxGame-VIP 权限节点常量。
 *
 * <p>plugin.yml、配置默认值和代码判断必须共用这里的节点名，
 * 避免权限顺序再次分叉。</p>
 */
public final class PermissionNodes {
    public static final String VIP_USE = "moboxgame.vip.use";
    public static final String VIP_ADMIN = "moboxgame.vip.admin";
    public static final String LEGACY_VIP_ADMIN = "moboxgame.admin.vip";
    public static final String VIP_PRIORITY = "moboxgame.vip.priority";
    public static final String VIP_JOIN_FULL = "moboxgame.vip.joinfull";

    /** 六档默认等级推荐权限。 */
    public static final String VIP = "moboxgame.vip.vip";
    public static final String VIP_PLUS = "moboxgame.vip.vip_plus";
    public static final String SVIP = "moboxgame.vip.svip";
    public static final String SVIP_PLUS = "moboxgame.vip.svip_plus";
    public static final String MVP = "moboxgame.vip.mvp";
    public static final String MVP_PLUS = "moboxgame.vip.mvp_plus";

    /** 旧三等级推荐节点，仅保留源码兼容，默认组已不再使用。 */
    @Deprecated
    public static final String VIP_BRONZE = "moboxgame.vip.bronze";
    @Deprecated
    public static final String VIP_SILVER = "moboxgame.vip.silver";
    @Deprecated
    public static final String VIP_GOLD = "moboxgame.vip.gold";

    private PermissionNodes() {
    }

    /**
     * 根据等级内部键生成推荐权限节点。
     */
    public static String vipLevel(String key) {
        return "moboxgame.vip." + key;
    }
}
