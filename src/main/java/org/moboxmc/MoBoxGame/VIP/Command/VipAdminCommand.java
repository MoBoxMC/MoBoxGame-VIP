package org.moboxmc.MoBoxGame.VIP.Command;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.moboxmc.MoBoxGame.Lib.Message.MessageService;
import org.moboxmc.MoBoxGame.Lib.Platform.LibLogger;
import org.moboxmc.MoBoxGame.VIP.API.VipLevel;
import org.moboxmc.MoBoxGame.VIP.API.VipOperationCode;
import org.moboxmc.MoBoxGame.VIP.API.VipOperationResult;
import org.moboxmc.MoBoxGame.VIP.API.VipStatus;
import org.moboxmc.MoBoxGame.VIP.MoBoxGameVIP;
import org.moboxmc.MoBoxGame.VIP.PermissionNodes;
import org.moboxmc.MoBoxGame.VIP.Service.VipServiceImpl;
import org.moboxmc.MoBoxGame.VIP.Util.DurationParser;
import org.moboxmc.MoBoxGame.VIP.Util.OfflineUuid;
import org.moboxmc.MoBoxGame.VIP.Util.TimeFormats;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * /vipadmin 管理命令。
 */
public final class VipAdminCommand implements CommandExecutor, TabCompleter {
    private final MoBoxGameVIP plugin;
    private final VipServiceImpl service;
    private final MessageService messages;
    private final LibLogger logger;

    public VipAdminCommand(MoBoxGameVIP plugin, VipServiceImpl service, MessageService messages, LibLogger logger) {
        this.plugin = plugin;
        this.service = service;
        this.messages = messages;
        this.logger = logger;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!hasAdminPermission(sender)) {
            sender.sendMessage(messages.getWithPrefix("general.no-permission"));
            return true;
        }
        if (args.length == 0 || "help".equalsIgnoreCase(args[0])) {
            sendList(sender,"admin.usage");
            return true;
        }
        String sub = args[0].toLowerCase();
        if ("reload".equalsIgnoreCase(sub)) {
            reload(sender);
            return true;
        }
        if ("info".equalsIgnoreCase(sub)) {
            if (args.length != 2) {
                sendList(sender,"admin.usage");
                return true;
            }
            info(sender,args[1]);
            return true;
        }
        if ("set".equalsIgnoreCase(sub)) {
            if (args.length < 4) {
                sendList(sender,"admin.usage");
                return true;
            }
            set(sender,args);
            return true;
        }
        if ("grant".equalsIgnoreCase(sub)) {
            if (args.length < 4) {
                sendList(sender,"admin.usage");
                return true;
            }
            grant(sender,args);
            return true;
        }
        if ("extend".equalsIgnoreCase(sub)) {
            if (args.length < 3) {
                sendList(sender,"admin.usage");
                return true;
            }
            extend(sender,args);
            return true;
        }
        if ("revoke".equalsIgnoreCase(sub)) {
            if (args.length < 2) {
                sendList(sender,"admin.usage");
                return true;
            }
            revoke(sender,args);
            return true;
        }
        sender.sendMessage(messages.getWithPrefix("general.unknown-subcommand","/vipadmin help"));
        return true;
    }

    private boolean hasAdminPermission(CommandSender sender) {
        return sender.hasPermission(plugin.getSettings().getAdminPermission())
                || sender.hasPermission(PermissionNodes.LEGACY_VIP_ADMIN);
    }

    private void info(final CommandSender sender, String token) {
        Target target;
        try {
            target = resolveTarget(token);
        } catch (IllegalArgumentException e) {
            sender.sendMessage(messages.getWithPrefix("admin.target-not-found",token));
            return;
        }
        service.load(target.uuid,target.name).whenComplete(
                new java.util.function.BiConsumer<VipStatus,Throwable>() {
                    @Override
                    public void accept(VipStatus status, Throwable throwable) {
                        if (throwable != null) {
                            logger.error("查询 VIP 数据失败：" + token,throwable);
                            sendSync(sender,messages.getWithPrefix("general.database-error"));
                            return;
                        }
                        sendInfo(sender,status);
                    }
                });
    }

    private void sendInfo(final CommandSender sender, final VipStatus status) {
        plugin.getServer().getScheduler().runTask(plugin,new Runnable() {
            @Override
            public void run() {
                long now = System.currentTimeMillis();
                boolean active = status.isActive(now);
                VipLevel level = service.getLevel(status.getLevel());
                Map<String,Object> values = new HashMap<String,Object>();
                values.put("uuid",String.valueOf(status.getUuid()));
                values.put("username",status.getUsername());
                values.put("level",String.valueOf(status.getLevel()));
                values.put("display",level == null ? "-" : level.getDisplayName());
                values.put("expiresAt",String.valueOf(status.getExpiresAt()));
                values.put("expiry",TimeFormats.formatDateTime(status.getExpiresAt(),
                        plugin.getSettings().getDateTimePattern(),plugin.getZoneId()));
                values.put("active",messages.get(active ? "admin.active-yes" : "admin.active-no"));
                values.put("updatedAt",TimeFormats.formatDateTime(status.getUpdatedAt(),
                        plugin.getSettings().getDateTimePattern(),plugin.getZoneId()));
                sender.sendMessage(messages.get("admin.info.header"));
                sender.sendMessage(messages.get("admin.info.uuid",values));
                sender.sendMessage(messages.get("admin.info.username",values));
                sender.sendMessage(messages.get("admin.info.level",values));
                sender.sendMessage(messages.get("admin.info.expires-at",values));
                sender.sendMessage(messages.get("admin.info.expires-text",values));
                sender.sendMessage(messages.get("admin.info.active",values));
                sender.sendMessage(messages.get("admin.info.updated-at",values));
            }
        });
    }

    private void set(CommandSender sender, String[] args) {
        Target target;
        try {
            target = resolveTarget(args[1]);
        } catch (IllegalArgumentException e) {
            sender.sendMessage(messages.getWithPrefix("admin.target-not-found",args[1]));
            return;
        }
        int level;
        try {
            level = Integer.parseInt(args[2]);
        } catch (NumberFormatException e) {
            sender.sendMessage(messages.getWithPrefix("general.invalid-level",levelList()));
            return;
        }
        long expiresAt;
        try {
            expiresAt = Long.parseLong(args[3]);
        } catch (NumberFormatException e) {
            sender.sendMessage(messages.getWithPrefix("general.invalid-expiry"));
            return;
        }
        String source = args.length >= 5 ? args[4] : "admin";
        handleOperation(sender,target,"set",service.set(target.uuid,target.name,level,expiresAt,
                source,senderName(sender)));
    }

    private void grant(CommandSender sender, String[] args) {
        Target target;
        try {
            target = resolveTarget(args[1]);
        } catch (IllegalArgumentException e) {
            sender.sendMessage(messages.getWithPrefix("admin.target-not-found",args[1]));
            return;
        }
        int level;
        long duration;
        try {
            level = Integer.parseInt(args[2]);
            duration = DurationParser.parseMillis(args[3]);
        } catch (NumberFormatException e) {
            sender.sendMessage(messages.getWithPrefix("general.invalid-level",levelList()));
            return;
        } catch (IllegalArgumentException e) {
            sender.sendMessage(messages.getWithPrefix("general.invalid-duration"));
            return;
        }
        String source = args.length >= 5 ? args[4] : "admin";
        handleOperation(sender,target,"grant",service.grant(target.uuid,target.name,level,duration,
                source,senderName(sender)));
    }

    private void extend(CommandSender sender, String[] args) {
        Target target;
        try {
            target = resolveTarget(args[1]);
        } catch (IllegalArgumentException e) {
            sender.sendMessage(messages.getWithPrefix("admin.target-not-found",args[1]));
            return;
        }
        long duration;
        try {
            duration = DurationParser.parseMillis(args[2]);
        } catch (IllegalArgumentException e) {
            sender.sendMessage(messages.getWithPrefix("general.invalid-duration"));
            return;
        }
        String source = args.length >= 4 ? args[3] : "admin";
        handleOperation(sender,target,"extend",service.extend(target.uuid,target.name,duration,
                source,senderName(sender)));
    }

    private void revoke(CommandSender sender, String[] args) {
        Target target;
        try {
            target = resolveTarget(args[1]);
        } catch (IllegalArgumentException e) {
            sender.sendMessage(messages.getWithPrefix("admin.target-not-found",args[1]));
            return;
        }
        String source = args.length >= 3 ? args[2] : "admin";
        handleOperation(sender,target,"revoke",service.revoke(target.uuid,target.name,
                source,senderName(sender)));
    }

    private void handleOperation(final CommandSender sender, final Target target, final String action,
                                 CompletableFuture<VipOperationResult> future) {
        future.whenComplete(new java.util.function.BiConsumer<VipOperationResult,Throwable>() {
            @Override
            public void accept(VipOperationResult result, Throwable throwable) {
                if (throwable != null) {
                    logger.error("VIP 管理操作异常：" + action + " " + target.displayName,throwable);
                    sendSync(sender,messages.getWithPrefix("general.database-error"));
                    return;
                }
                if (!result.isSuccess()) {
                    sendOperationFailure(sender,target,result);
                    return;
                }
                VipStatus status = result.getStatus();
                Map<String,Object> values = new HashMap<String,Object>();
                values.put("player",target.displayName);
                values.put("level",String.valueOf(status.getLevel()));
                values.put("expiry",TimeFormats.formatDateTime(status.getExpiresAt(),
                        plugin.getSettings().getDateTimePattern(),plugin.getZoneId()));
                String key;
                if ("grant".equals(action)) {
                    key = "admin.grant-success";
                } else if ("set".equals(action)) {
                    key = "admin.set-success";
                } else if ("extend".equals(action)) {
                    key = "admin.extend-success";
                } else {
                    key = "admin.revoke-success";
                }
                sendSync(sender,messages.prefix() + messages.get(key,values));
            }
        });
    }

    private void sendOperationFailure(CommandSender sender, Target target, VipOperationResult result) {
        String key;
        switch (result.getCode()) {
            case INVALID_LEVEL:
                key = "general.invalid-level";
                sendSync(sender,messages.getWithPrefix(key,levelList()));
                return;
            case INVALID_DURATION:
                key = "general.invalid-duration";
                sendSync(sender,messages.getWithPrefix(key));
                return;
            case INVALID_EXPIRY:
                key = "general.invalid-expiry";
                sendSync(sender,messages.getWithPrefix(key));
                return;
            case NOT_ACTIVE:
                sendSync(sender,messages.getWithPrefix("admin.not-active",target.displayName));
                return;
            case PLAYER_OFFLINE:
                key = "general.player-offline";
                break;
            case DATABASE_ERROR:
                key = "general.database-error";
                break;
            default:
                key = "general.internal-error";
                break;
        }
        sendSync(sender,messages.getWithPrefix(key));
    }

    private void reload(CommandSender sender) {
        boolean reloaded;
        try {
            reloaded = plugin.reloadPluginConfig();
        } catch (Exception e) {
            logger.error("重载配置失败",e);
            sendSync(sender,messages.getWithPrefix("general.reload-failed",e.getMessage()));
            return;
        }
        sendSync(sender,messages.getWithPrefix("general.reload-success"));
        if (reloaded && plugin.isLastReloadDatabaseChanged()) {
            sendSync(sender,messages.getWithPrefix("general.database-changed-restart"));
        }
    }

    private Target resolveTarget(String token) {
        Player online = Bukkit.getPlayerExact(token);
        if (online != null) {
            return new Target(online.getUniqueId(),online.getName(),online.getName());
        }
        try {
            UUID uuid = UUID.fromString(token);
            String knownName = service.getStatus(uuid).getUsername();
            String displayName = knownName == null || knownName.isEmpty() ? token : knownName;
            return new Target(uuid,knownName,displayName);
        } catch (IllegalArgumentException ignored) {
            //不是 UUID，继续按离线玩家名解析
        }
        String username = token == null ? "" : token.trim();
        if (username.isEmpty() || username.length() > 16) {
            throw new IllegalArgumentException("玩家名无效");
        }
        return new Target(OfflineUuid.fromUsername(username),username,username);
    }

    private String senderName(CommandSender sender) {
        return sender instanceof Player ? sender.getName() : "console";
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

    private void sendList(CommandSender sender, String key) {
        for (String line : messages.getList(key)) {
            sender.sendMessage(line);
        }
    }

    private void sendSync(final CommandSender sender, final String message) {
        plugin.getServer().getScheduler().runTask(plugin,new Runnable() {
            @Override
            public void run() {
                sender.sendMessage(message);
            }
        });
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!hasAdminPermission(sender)) {
            return new ArrayList<String>();
        }
        if (args.length == 1) {
            return filter(Arrays.asList("help","info","set","grant","extend","revoke","reload"),args[0]);
        }
        if (args.length == 2 && !"reload".equalsIgnoreCase(args[0])) {
            List<String> names = new ArrayList<String>();
            for (Player player : Bukkit.getOnlinePlayers()) {
                names.add(player.getName());
            }
            return filter(names,args[1]);
        }
        if (args.length == 3 && ("set".equalsIgnoreCase(args[0]) || "grant".equalsIgnoreCase(args[0]))) {
            List<String> levels = new ArrayList<String>();
            for (VipLevel level : plugin.getLevelCatalog().asList()) {
                levels.add(String.valueOf(level.getLevel()));
            }
            return filter(levels,args[2]);
        }
        if ((args.length == 3 && "extend".equalsIgnoreCase(args[0]))
                || (args.length == 4 && "grant".equalsIgnoreCase(args[0]))) {
            return filter(Arrays.asList("1d","7d","30d","90d","1y"),args[args.length - 1]);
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

    private static final class Target {
        private final UUID uuid;
        private final String name;
        private final String displayName;

        private Target(UUID uuid, String name, String displayName) {
            this.uuid = uuid;
            this.name = name;
            this.displayName = displayName;
        }
    }
}