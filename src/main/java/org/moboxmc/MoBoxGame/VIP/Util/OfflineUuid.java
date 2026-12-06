package org.moboxmc.MoBoxGame.VIP.Util;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * 离线模式玩家 UUID 工具。
 *
 * <p>MoBoxGames 后端统一为 online-mode=false，离线 UUID 算法与
 * Bukkit/Spigot 离线玩家规则一致。</p>
 */
public final class OfflineUuid {
    private OfflineUuid() {
    }

    public static UUID fromUsername(String username) {
        if (username == null || username.trim().isEmpty()) {
            throw new IllegalArgumentException("玩家名不能为空");
        }
        String normalized = username.trim();
        if (normalized.length() > 16) {
            throw new IllegalArgumentException("Minecraft 玩家名不能超过 16 个字符");
        }
        return UUID.nameUUIDFromBytes(
                ("OfflinePlayer:" + normalized).getBytes(StandardCharsets.UTF_8));
    }
}