package org.moboxmc.MoBoxGame.VIP.LuckPerms;

import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.model.data.DataMutateResult;
import net.luckperms.api.model.user.User;
import net.luckperms.api.model.user.UserManager;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.types.InheritanceNode;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * LuckPerms API 同步桥。
 *
 * <p>只通过 LuckPerms 公共 API 修改用户继承组与主组，不直接读写
 * LuckPerms 数据库表。</p>
 */
public final class LuckPermsSync {
    private final Plugin plugin;
    private volatile LuckPerms luckPerms;
    private volatile Set<String> managedGroups;

    public LuckPermsSync(Plugin plugin) {
        this.plugin = plugin;
    }

    public boolean initialize(Set<String> groups) {
        this.managedGroups = groups;
        if (Bukkit.getPluginManager().getPlugin("LuckPerms") == null) {
            return false;
        }
        try {
            this.luckPerms = LuckPermsProvider.get();
            return this.luckPerms != null;
        } catch (RuntimeException e) {
            this.luckPerms = null;
            return false;
        }
    }

    public boolean isAvailable() {
        return luckPerms != null;
    }

    public void updateManagedGroups(Set<String> groups) {
        this.managedGroups = groups;
    }

    /**
     * 将玩家同步到目标组。
     *
     * @param uuid 玩家 UUID
     * @param targetGroup 目标 LuckPerms 组
     * @param callback 完成回调，可能运行在 LuckPerms 线程
     */
    public void syncGroup(final UUID uuid, final String targetGroup, final SyncCallback callback) {
        final LuckPerms api = luckPerms;
        final Set<String> groups = managedGroups;
        if (api == null) {
            if (callback != null) {
                callback.onComplete(false,"LuckPerms 不可用");
            }
            return;
        }
        final String normalizedTarget = targetGroup == null || targetGroup.trim().isEmpty()
                ? "default" : targetGroup.trim();
        UserManager userManager = api.getUserManager();
        userManager.loadUser(uuid).thenCompose(new Function<User,CompletableFuture<Void>>() {
            @Override
            public CompletableFuture<Void> apply(User user) {
                user.data().clear(new Predicate<Node>() {
                    @Override
                    public boolean test(Node node) {
                        Optional<InheritanceNode> inheritance = NodeType.INHERITANCE.tryCast(node);
                        if (!inheritance.isPresent() || groups == null) {
                            return false;
                        }
                        return groups.contains(inheritance.get().getGroupName().toLowerCase(Locale.ROOT));
                    }
                });

                if (!normalizedTarget.equalsIgnoreCase("default")) {
                    if (api.getGroupManager().getGroup(normalizedTarget) == null) {
                        plugin.getLogger().warning("LuckPerms 目标组不存在，仍会写入组节点：" + normalizedTarget);
                    }
                    DataMutateResult addResult = user.data().add(
                            InheritanceNode.builder(normalizedTarget).build());
                    if (addResult != DataMutateResult.SUCCESS
                            && addResult != DataMutateResult.FAIL_ALREADY_HAS) {
                        plugin.getLogger().warning("LuckPerms 添加组节点未成功："
                                + uuid + " -> " + normalizedTarget + "，结果 " + addResult.name());
                    }
                }
                user.setPrimaryGroup(normalizedTarget);
                return userManager.saveUser(user);
            }
        }).whenComplete(new BiConsumer<Void,Throwable>() {
            @Override
            public void accept(Void ignored, Throwable throwable) {
                if (throwable == null) {
                    if (callback != null) {
                        callback.onComplete(true,"");
                    }
                } else {
                    plugin.getLogger().warning("LuckPerms 同步失败：玩家 " + uuid
                            + "，目标组 " + normalizedTarget + "，原因 " + throwable.getMessage());
                    if (callback != null) {
                        callback.onComplete(false,throwable.getMessage());
                    }
                }
            }
        });
    }

    /**
     * 检查 LuckPerms 中是否已经创建目标组。
     */
    public boolean groupExists(String group) {
        LuckPerms api = luckPerms;
        return api != null && api.getGroupManager().getGroup(group) != null;
    }

    public interface SyncCallback {
        void onComplete(boolean success, String error);
    }
}