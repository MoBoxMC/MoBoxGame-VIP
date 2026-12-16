package org.moboxmc.MoBoxGame.VIP.Listener;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.moboxmc.MoBoxGame.Lib.Message.MessageService;
import org.moboxmc.MoBoxGame.Lib.Platform.LibLogger;
import org.moboxmc.MoBoxGame.Lib.Util.TimeUtil;
import org.moboxmc.MoBoxGame.VIP.API.VipLevel;
import org.moboxmc.MoBoxGame.VIP.API.VipStatus;
import org.moboxmc.MoBoxGame.VIP.MoBoxGameVIP;
import org.moboxmc.MoBoxGame.VIP.Service.VipServiceImpl;
import org.moboxmc.MoBoxGame.VIP.Util.TimeFormats;

import java.util.HashMap;
import java.util.Map;

/**
 * 玩家加入时加载 VIP 数据、同步 LuckPerms 并执行可选的每日奖励。
 */
public final class PlayerJoinListener implements Listener {
    private final MoBoxGameVIP plugin;
    private final VipServiceImpl service;
    private final MessageService messages;
    private final LibLogger logger;

    public PlayerJoinListener(MoBoxGameVIP plugin, VipServiceImpl service, MessageService messages, LibLogger logger) {
        this.plugin = plugin;
        this.service = service;
        this.messages = messages;
        this.logger = logger;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerJoin(final PlayerJoinEvent event) {
        final Player player = event.getPlayer();
        service.load(player.getUniqueId(),player.getName()).whenComplete(
                new java.util.function.BiConsumer<VipStatus,Throwable>() {
                    @Override
                    public void accept(VipStatus status, Throwable throwable) {
                        if (throwable != null) {
                            logger.error("玩家加入时加载 VIP 失败：" + player.getName(),throwable);
                            return;
                        }
                        if (plugin.getSettings().isSyncLuckPermsOnJoin()) {
                            plugin.getServer().getScheduler().runTask(plugin,new Runnable() {
                                @Override
                                public void run() {
                                    service.syncLuckPerms(player.getUniqueId());
                                }
                            });
                        }
                        if (plugin.getSettings().isAutoClaimDailyOnJoin()
                                && status.getActiveLevel() > 0
                                && status.getRemainingMillis(status.getActiveLevel(),System.currentTimeMillis()) > 0L) {
                            service.claimDailyReward(player.getUniqueId(),player.getName());
                        }
                        if (plugin.getSettings().isShowStatusOnJoin()) {
                            sendJoinSummary(player,status);
                        }
                    }
                });
    }

    private void sendJoinSummary(final Player player, final VipStatus status) {
        plugin.getServer().getScheduler().runTaskLater(plugin,new Runnable() {
            @Override
            public void run() {
                if (!player.isOnline()) {
                    return;
                }
                long now = System.currentTimeMillis();
                int activeLevel = status.getActiveLevel();
                long remainingMillis = status.getRemainingMillis(activeLevel,now);
                if (activeLevel > 0 && remainingMillis > 0L) {
                    VipLevel level = service.getLevel(activeLevel);
                    Map<String,Object> values = new HashMap<String,Object>();
                    values.put("display",level == null ? "VIP" : level.getDisplayName());
                    values.put("remaining",TimeUtil.formatDuration(remainingMillis));
                    values.put("multiplier",TimeFormats.formatMultiplier(
                            service.getMultiplier(player.getUniqueId()),
                            plugin.getSettings().getMultiplierPattern()));
                    player.sendMessage(messages.prefix() + messages.get("vip.join.active",values));
                }
            }
        },20L);
    }
}
