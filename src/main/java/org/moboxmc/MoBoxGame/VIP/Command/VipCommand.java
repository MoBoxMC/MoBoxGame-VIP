package org.moboxmc.MoBoxGame.VIP.Command;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.moboxmc.MoBoxGame.Lib.Message.MessageService;
import org.moboxmc.MoBoxGame.Lib.Platform.LibLogger;
import org.moboxmc.MoBoxGame.Lib.Util.TimeUtil;
import org.moboxmc.MoBoxGame.VIP.API.VipDailyRewardCode;
import org.moboxmc.MoBoxGame.VIP.API.VipDailyRewardResult;
import org.moboxmc.MoBoxGame.VIP.API.VipGrant;
import org.moboxmc.MoBoxGame.VIP.API.VipLevel;
import org.moboxmc.MoBoxGame.VIP.API.VipStatus;
import org.moboxmc.MoBoxGame.VIP.MoBoxGameVIP;
import org.moboxmc.MoBoxGame.VIP.PermissionNodes;
import org.moboxmc.MoBoxGame.VIP.Service.VipServiceImpl;
import org.moboxmc.MoBoxGame.VIP.Util.TimeFormats;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * /vip 玩家命令。
 */
public final class VipCommand implements CommandExecutor, TabCompleter {
    private final MoBoxGameVIP plugin;
    private final VipServiceImpl service;
    private final MessageService messages;
    private final LibLogger logger;

    public VipCommand(MoBoxGameVIP plugin, VipServiceImpl service, MessageService messages, LibLogger logger) {
        this.plugin = plugin;
        this.service = service;
        this.messages = messages;
        this.logger = logger;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(messages.getWithPrefix("general.player-only"));
            return true;
        }
        Player player = (Player) sender;
        if (!player.hasPermission(PermissionNodes.VIP_USE)) {
            player.sendMessage(messages.getWithPrefix("general.no-permission"));
            return true;
        }
        if (args.length == 0 || "info".equalsIgnoreCase(args[0])) {
            showStatus(player);
            return true;
        }
        if ("help".equalsIgnoreCase(args[0])) {
            sendList(player,"vip.help");
            return true;
        }
        if ("reward".equalsIgnoreCase(args[0])) {
            claimReward(player);
            return true;
        }
        player.sendMessage(messages.getWithPrefix("general.unknown-subcommand","/vip help"));
        return true;
    }

    private void showStatus(final Player player) {
        VipStatus cached = service.getStatus(player.getUniqueId());
        if (cached.getUpdatedAt() <= 0L) {
            service.load(player.getUniqueId(),player.getName()).whenComplete(
                    new java.util.function.BiConsumer<VipStatus,Throwable>() {
                        @Override
                        public void accept(VipStatus status, Throwable throwable) {
                            if (throwable != null) {
                                logger.error("读取玩家 VIP 状态失败：" + player.getName(),throwable);
                                sendSync(player,messages.getWithPrefix("general.internal-error"));
                                return;
                            }
                            sendStatusSync(player,status);
                        }
                    });
            return;
        }
        sendStatusSync(player,cached);
    }

    private void sendStatusSync(final Player player, final VipStatus status) {
        plugin.getServer().getScheduler().runTask(plugin,new Runnable() {
            @Override
            public void run() {
                if (!player.isOnline()) {
                    return;
                }
                long now = System.currentTimeMillis();
                boolean active = status.isActive(now);
                player.sendMessage(messages.get("vip.status.header"));
                if (active) {
                    VipLevel level = service.getLevel(status.getLevel());
                    String display = level == null ? String.valueOf(status.getLevel()) : level.getDisplayName();
                    Map<String,Object> values = new HashMap<String,Object>();
                    values.put("level",String.valueOf(status.getLevel()));
                    values.put("display",display);
                    values.put("expiry",TimeFormats.formatDateTime(status.getExpiresAt(),
                            plugin.getSettings().getDateTimePattern(),plugin.getZoneId()));
                    values.put("remaining",TimeUtil.formatDuration(status.getRemainingMillis(now)));
                    values.put("multiplier",TimeFormats.formatMultiplier(
                            service.getMultiplier(player.getUniqueId()),
                            plugin.getSettings().getMultiplierPattern()));
                    player.sendMessage(messages.get("vip.status.level",values));
                    player.sendMessage(messages.get("vip.status.active"));
                    player.sendMessage(messages.get("vip.status.expiry",values));
                    player.sendMessage(messages.get("vip.status.remaining",values));
                    player.sendMessage(messages.get("vip.status.multiplier",values));
                    player.sendMessage(messages.get(service.hasJoinFull(player.getUniqueId())
                            ? "vip.status.join-full-yes" : "vip.status.join-full-no"));
                    values.put("priority",String.valueOf(service.getQueuePriority(player.getUniqueId())));
                    player.sendMessage(messages.get("vip.status.priority",values));
                    List<VipGrant> grants = service.getActiveGrants(player.getUniqueId());
                    if (!grants.isEmpty()) {
                        player.sendMessage(messages.get("vip.status.grants-header"));
                        for (VipGrant grant : grants) {
                            VipLevel grantLevel = service.getLevel(grant.getLevel());
                            values.put("level",String.valueOf(grant.getLevel()));
                            values.put("display",grantLevel == null
                                    ? String.valueOf(grant.getLevel()) : grantLevel.getDisplayName());
                            values.put("expiry",TimeFormats.formatDateTime(grant.getExpiresAt(),
                                    plugin.getSettings().getDateTimePattern(),plugin.getZoneId()));
                            values.put("remaining",TimeUtil.formatDuration(grant.getRemainingMillis(now)));
                            player.sendMessage(messages.get("vip.status.grant-line",values));
                        }
                    }
                    if (plugin.isDailyRewardEnabled() && level != null && level.hasDailyReward()) {
                        player.sendMessage(messages.get("vip.status.daily-ready"));
                    } else {
                        player.sendMessage(messages.get("vip.status.daily-disabled"));
                    }
                } else {
                    player.sendMessage(messages.get("vip.status.inactive"));
                    if (plugin.isDailyRewardEnabled()) {
                        player.sendMessage(messages.get("vip.status.daily-disabled"));
                    }
                }
                player.sendMessage(messages.get("vip.status.footer"));
            }
        });
    }

    private void claimReward(final Player player) {
        CompletableFuture<VipDailyRewardResult> future = service.claimDailyReward(
                player.getUniqueId(),player.getName());
        future.whenComplete(new java.util.function.BiConsumer<VipDailyRewardResult,Throwable>() {
            @Override
            public void accept(VipDailyRewardResult result, Throwable throwable) {
                if (throwable != null) {
                    logger.error("领取每日奖励异常：" + player.getName(),throwable);
                    sendSync(player,messages.getWithPrefix("general.database-error"));
                    return;
                }
                if (result.getCode() != VipDailyRewardCode.SUCCESS) {
                    sendSync(player,messages.getWithPrefix(messageKey(result.getCode())));
                }
            }
        });
    }

    private String messageKey(VipDailyRewardCode code) {
        switch (code) {
            case ALREADY_CLAIMED:
                return "daily.already-claimed";
            case NOT_VIP:
                return "daily.not-vip";
            case NOT_CONFIGURED:
                return "daily.disabled";
            case PLAYER_OFFLINE:
                return "general.player-offline";
            case DATABASE_ERROR:
                return "general.database-error";
            default:
                return "general.internal-error";
        }
    }

    private void sendList(Player player, String key) {
        for (String line : messages.getList(key)) {
            player.sendMessage(line);
        }
    }

    private void sendSync(final Player player, final String message) {
        plugin.getServer().getScheduler().runTask(plugin,new Runnable() {
            @Override
            public void run() {
                if (player.isOnline()) {
                    player.sendMessage(message);
                }
            }
        });
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!(sender instanceof Player) || args.length != 1) {
            return new ArrayList<String>();
        }
        List<String> options = Arrays.asList("help","reward","info");
        List<String> result = new ArrayList<String>();
        for (String option : options) {
            if (option.startsWith(args[0].toLowerCase())) {
                result.add(option);
            }
        }
        return result;
    }
}