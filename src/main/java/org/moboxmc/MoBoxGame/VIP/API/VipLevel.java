package org.moboxmc.MoBoxGame.VIP.API;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 文件化 VIP 等级定义。
 */
public final class VipLevel {
    private final int level;
    private final String key;
    private final String displayName;
    private final String group;
    private final double multiplier;
    private final int queuePriority;
    private final String permission;
    private final boolean joinFull;
    private final String dailyRewardKey;
    private final List<String> dailyRewardCommands;
    private final List<String> dailyRewardMessages;

    public VipLevel(int level, String key, String displayName, String group,
                    double multiplier, int queuePriority, String permission, boolean joinFull,
                    String dailyRewardKey, List<String> dailyRewardCommands,
                    List<String> dailyRewardMessages) {
        this.level = level;
        this.key = key;
        this.displayName = displayName;
        this.group = group;
        this.multiplier = multiplier;
        this.queuePriority = queuePriority;
        this.permission = permission;
        this.joinFull = joinFull;
        this.dailyRewardKey = dailyRewardKey;
        this.dailyRewardCommands = immutableCopy(dailyRewardCommands);
        this.dailyRewardMessages = immutableCopy(dailyRewardMessages);
    }

    private static List<String> immutableCopy(List<String> source) {
        if (source == null || source.isEmpty()) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(new ArrayList<String>(source));
    }

    public int getLevel() {
        return level;
    }

    public String getKey() {
        return key;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getGroup() {
        return group;
    }

    public double getMultiplier() {
        return multiplier;
    }

    public int getQueuePriority() {
        return queuePriority;
    }

    public String getPermission() {
        return permission;
    }

    public boolean isJoinFull() {
        return joinFull;
    }

    public String getDailyRewardKey() {
        return dailyRewardKey;
    }

    public List<String> getDailyRewardCommands() {
        return dailyRewardCommands;
    }

    public List<String> getDailyRewardMessages() {
        return dailyRewardMessages;
    }

    public boolean hasDailyReward() {
        return !dailyRewardCommands.isEmpty() || !dailyRewardMessages.isEmpty();
    }
}