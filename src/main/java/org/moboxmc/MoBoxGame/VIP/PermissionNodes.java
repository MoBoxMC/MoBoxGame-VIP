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
    public static final String VIP_BRONZE = "moboxgame.vip.bronze";
    public static final String VIP_SILVER = "moboxgame.vip.silver";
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