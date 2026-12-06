package org.moboxmc.MoBoxGame.VIP.API;

import org.bukkit.Bukkit;

/**
 * 其他 Spigot 插件获取 VIP API 的便捷入口。
 */
public final class VipApiProvider {
    private VipApiProvider() {
    }

    /**
     * 通过 Bukkit 服务管理器读取 VIP API。
     *
     * @return 已加载的 API；VIP 插件未启用时返回 null
     */
    public static VipApi get() {
        return Bukkit.getServicesManager().load(VipApi.class);
    }
}