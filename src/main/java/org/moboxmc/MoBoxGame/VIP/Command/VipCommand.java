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
import org.moboxmc.MoBoxGame.VIP.API.VipLevel;
import org.moboxmc.MoBoxGame.VIP.API.VipOperationCode;
import org.moboxmc.MoBoxGame.VIP.API.VipOperationResult;
import org.moboxmc.MoBoxGame.VIP.API.VipStatus;
import org.moboxmc.MoBoxGame.VIP.MoBoxGameVIP;
import org.moboxmc.MoBoxGame.VIP.PermissionNodes;
import org.moboxmc.MoBoxGame.VIP.Service.VipServiceImpl;
import org.moboxmc.MoBoxGame.VIP.Util.TimeFormats;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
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
        if ("switch".equalsIgnoreCase(args[0])) {
            switchActive(player,args);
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

    private void sendStatusSync(final Player player, final VipStatus fallback) {
        plugin.getServer().getScheduler().runTask(plugin,new Runnable() {
            @Override
            public void run() {
                if (!player.isOnline()) {
                    return;
                }
                long now = System.currentTimeMillis();
                VipStatus current = service.getStatus(player.getUniqueId());
                VipStatus status = current.getUpdatedAt() > 0L ? current : fallback;
                int activeLevel = status.getActiveLevel();
                long activeRemaining = status.getRemainingMillis(activeLevel,now);
                player.sendMessage(messages.get("vip.status.header"));
                if (activeLevel > 0 && activeRemaining > 0L) {
                    VipLevel level = service.getLevel(activeLevel);
                    Map<String,Object> values = new HashMap<String,Object>();
                    values.put("level",String.valueOf(activeLevel));
                    values.put("display",level == null ? String.valueOf(activeLevel) : level.getDisplayName());
                    values.put("remaining",TimeUtil.formatDuration(activeRemaining));
                    values.put("multiplier",TimeFormats.formatMultiplier(
                            service.getMultiplier(player.getUniqueId()),
                            plugin.getSettings().getMultiplierPattern()));
                    long cooldown = status.getCooldownRemainingMillis(now);
                    values.put("cooldown",cooldown > 0L
                            ? TimeUtil.formatDuration(cooldown) : messages.get("vip.status.cooldown-ready"));
                    player.sendMessage(messages.get("vip.status.level",values));
                    player.sendMessage(messages.get("vip.status.active"));
                    player.sendMessage(messages.get("vip.status.remaining",values));
                    player.sendMessage(messages.get("vip.status.cooldown",values));
                    player.sendMessage(messages.get("vip.status.multiplier",values));
                    player.sendMessage(messages.get(service.hasJoinFull(player.getUniqueId())
                            ? "vip.status.join-full-yes" : "vip.status.join-full-no"));
                    values.put("priority",String.valueOf(service.getQueuePriority(player.getUniqueId())));
                    player.sendMessage(messages.get("vip.status.priority",values));
                    sendBalances(player,status,now);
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
    private void sendBalances(Player player, VipStatus status, long now) {
        final List<Map.Entry<Integer,Long>> entries = new ArrayList<Map.Entry<Integer,Long>>(
                status.getRemainingByLevel().entrySet());
        if (entries.isEmpty()) {
            return;
        }
        Collections.sort(entries,new Comparator<Map.Entry<Integer,Long>>() {
            @Override public int compare(Map.Entry<Integer,Long> left, Map.Entry<Integer,Long> right) {
                return Integer.compare(right.getKey().intValue(),left.getKey().intValue());
            }
        });
        int activeLevel = status.getActiveLevel();
        player.sendMessage(messages.get("vip.status.balances-header"));
        Map<String,Object> values = new HashMap<String,Object>();
        for (Map.Entry<Integer,Long> entry : entries) {
            int levelNumber = entry.getKey().intValue();
            long remaining = status.getRemainingMillis(levelNumber,now);
            if (remaining <= 0L) {
                continue;
            }
            VipLevel level = service.getLevel(levelNumber);
            values.put("level",String.valueOf(levelNumber));
            values.put("display",level == null ? String.valueOf(levelNumber) : level.getDisplayName());
            values.put("remaining",TimeUtil.formatDuration(remaining));
            values.put("current",levelNumber == activeLevel
                    ? messages.get("vip.status.balance-current") : "");
            player.sendMessage(messages.get("vip.status.balance-line",values));
        }
    }

    private void switchActive(final Player player, String[] args) {
        if (args.length != 2) {
            player.sendMessage(messages.getWithPrefix("vip.switch.usage"));
            return;
        }
        int targetLevel;
        try {
            targetLevel = Integer.parseInt(args[1]);
        } catch (NumberFormatException e) {
            player.sendMessage(messages.getWithPrefix("general.invalid-level",levelList()));
            return;
        }
        if (service.getLevel(targetLevel) == null) {
            player.sendMessage(messages.getWithPrefix("general.invalid-level",levelList()));
            return;
        }
        service.switchActive(player.getUniqueId(),player.getName(),targetLevel).whenComplete(
                new java.util.function.BiConsumer<VipOperationResult,Throwable>() {
                    @Override
                    public void accept(VipOperationResult result, Throwable throwable) {
                        if (throwable != null) {
                            logger.error("切换 VIP 等级异常：" + player.getName(),throwable);
                            sendSync(player,messages.getWithPrefix("general.database-error"));
                            return;
                        }
                        sendSwitchResult(player,result);
                    }
                });
    }

    private void sendSwitchResult(final Player player, final VipOperationResult result) {
        plugin.getServer().getScheduler().runTask(plugin,new Runnable() {
            @Override
            public void run() {
                if (!player.isOnline()) {
                    return;
                }
                sendSwitchResultSync(player,result);
            }
        });
    }

    private void sendSwitchResultSync(Player player, VipOperationResult result) {
        if (result.isSuccess()) {
            VipStatus status = result.getStatus();
            int activeLevel = status == null ? 0 : status.getActiveLevel();
            VipLevel level = service.getLevel(activeLevel);
            Map<String,Object> values = new HashMap<String,Object>();
            values.put("level",String.valueOf(activeLevel));
            values.put("display",level == null ? String.valueOf(activeLevel) : level.getDisplayName());
            values.put("remaining",status == null ? "-" : TimeUtil.formatDuration(status.getActiveRemainingMillis()));
            values.put("nextSwitch",result.getNextSwitchAt() > 0L
                    ? TimeFormats.formatDateTime(result.getNextSwitchAt(),
                    plugin.getSettings().getDateTimePattern(),plugin.getZoneId())
                    : messages.get("vip.switch.ready"));
            player.sendMessage(messages.prefix() + messages.get("vip.switch.success",values));
            return;
        }
        switch (result.getCode()) {
            case SWITCH_COOLDOWN:
                player.sendMessage(messages.prefix() + messages.get("vip.switch.cooldown",
                        TimeUtil.formatDuration(result.getCooldownRemainingMillis())));
                break;
            case TARGET_NOT_OWNED:
                player.sendMessage(messages.prefix() + messages.get("vip.switch.target-not-owned"));
                break;
            case ALREADY_ACTIVE:
                player.sendMessage(messages.prefix() + messages.get("vip.switch.already-active"));
                break;
            case INVALID_LEVEL:
                player.sendMessage(messages.getWithPrefix("general.invalid-level",levelList()));
                break;
            case DATABASE_ERROR:
                player.sendMessage(messages.getWithPrefix("general.database-error"));
                break;
            default:
                player.sendMessage(messages.getWithPrefix("general.internal-error"));
                break;
        }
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

    private String levelList() {
        StringBuilder result = new StringBuilder();
        for (VipLevel level : plugin.getLevelCatalog().asList()) {
            if (result.length() > 0) {
                result.append(',');
            }
            result.append(level.getLevel());
        }
        return result.toString();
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
        if (!(sender instanceof Player)) {
            return new ArrayList<String>();
        }
        if (args.length == 1) {
            return filter(Arrays.asList("help","reward","info","switch"),args[0]);
        }
        if (args.length == 2 && "switch".equalsIgnoreCase(args[0])) {
            List<String> levels = new ArrayList<String>();
            for (VipLevel level : plugin.getLevelCatalog().asList()) {
                levels.add(String.valueOf(level.getLevel()));
            }
            return filter(levels,args[1]);
        }
        return new ArrayList<String>();
    }

    private List<String> filter(List<String> options, String prefix) {
        String lower = prefix == null ? "" : prefix.toLowerCase();
        List<String> result = new ArrayList<String>();
        for (String option : options) {
            if (option.toLowerCase().startsWith(lower)) {
                result.add(option);
            }
        }
        return result;
    }
}
