package org.moboxmc.MoBoxGame.VIP.Config;

import org.moboxmc.MoBoxGame.Lib.Config.Config;
import org.moboxmc.MoBoxGame.VIP.PermissionNodes;

import java.text.DecimalFormat;
import java.text.SimpleDateFormat;

/**
 * 主配置快照。
 */
public final class VipSettings {
    private final int configVersion;
    private final String messagesFile;
    private final String mysqlFile;
    private final String vipFile;
    private final boolean luckPermsEnabled;
    private final boolean luckPermsFailOnMissing;
    private final String defaultGroup;
    private final int expiryCheckIntervalSeconds;
    private final int switchCooldownSeconds;
    private final boolean expiryNotifyPlayer;
    private final boolean syncLuckPermsOnJoin;
    private final boolean showStatusOnJoin;
    private final boolean autoClaimDailyOnJoin;
    private final boolean dailyRewardEnabled;
    private final String dailyRewardTimeZone;
    private final int dailyRewardResetHour;
    private final String joinFullPermission;
    private final String priorityPermission;
    private final String adminPermission;
    private final String dateTimePattern;
    private final String multiplierPattern;

    private VipSettings(int configVersion, String messagesFile, String mysqlFile, String vipFile,
                        boolean luckPermsEnabled, boolean luckPermsFailOnMissing, String defaultGroup,
                        int expiryCheckIntervalSeconds, int switchCooldownSeconds,
                        boolean expiryNotifyPlayer,
                        boolean syncLuckPermsOnJoin, boolean showStatusOnJoin,
                        boolean autoClaimDailyOnJoin, boolean dailyRewardEnabled,
                        String dailyRewardTimeZone, int dailyRewardResetHour,
                        String joinFullPermission, String priorityPermission, String adminPermission,
                        String dateTimePattern, String multiplierPattern) {
        this.configVersion = configVersion;
        this.messagesFile = messagesFile;
        this.mysqlFile = mysqlFile;
        this.vipFile = vipFile;
        this.luckPermsEnabled = luckPermsEnabled;
        this.luckPermsFailOnMissing = luckPermsFailOnMissing;
        this.defaultGroup = defaultGroup;
        this.expiryCheckIntervalSeconds = expiryCheckIntervalSeconds;
        this.switchCooldownSeconds = switchCooldownSeconds;
        this.expiryNotifyPlayer = expiryNotifyPlayer;
        this.syncLuckPermsOnJoin = syncLuckPermsOnJoin;
        this.showStatusOnJoin = showStatusOnJoin;
        this.autoClaimDailyOnJoin = autoClaimDailyOnJoin;
        this.dailyRewardEnabled = dailyRewardEnabled;
        this.dailyRewardTimeZone = dailyRewardTimeZone;
        this.dailyRewardResetHour = dailyRewardResetHour;
        this.joinFullPermission = joinFullPermission;
        this.priorityPermission = priorityPermission;
        this.adminPermission = adminPermission;
        this.dateTimePattern = dateTimePattern;
        this.multiplierPattern = multiplierPattern;
    }

    public static VipSettings fromConfig(Config config) {
        int interval = config.getInt("expiry.check-interval-seconds",60);
        if (interval < 10) {
            interval = 10;
        }
        int switchCooldownSeconds = config.getInt("switch-cooldown-seconds",3600);
        if (switchCooldownSeconds < 0) {
            switchCooldownSeconds = 0;
        }
        int resetHour = config.getInt("daily-reward.reset-hour",0);
        if (resetHour < 0 || resetHour > 23) {
            resetHour = 0;
        }
        String dateTimePattern = config.getString("format.date-time","yyyy-MM-dd HH:mm:ss");
        String multiplierPattern = config.getString("format.multiplier","0.##");
        try {
            new SimpleDateFormat(dateTimePattern);
            new DecimalFormat(multiplierPattern);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("format.date-time 或 format.multiplier 配置无效",e);
        }
        return new VipSettings(
                config.getInt("config-version",VipConfigMigration.CURRENT_CONFIG_VERSION),
                config.getString("messages.file","messages.yml"),
                config.getString("storage.file","mysql.yml"),
                config.getString("levels.file","vip.yml"),
                config.getBoolean("luckperms.enabled",true),
                config.getBoolean("luckperms.fail-on-missing",true),
                config.getString("luckperms.default-group","default"),
                interval,
                switchCooldownSeconds,
                config.getBoolean("expiry.notify-player",true),
                config.getBoolean("join.sync-luckperms",true),
                config.getBoolean("join.show-status",true),
                config.getBoolean("join.auto-claim-daily-reward",false),
                config.getBoolean("daily-reward.enabled",true),
                config.getString("daily-reward.time-zone","Asia/Shanghai"),
                resetHour,
                config.getString("permissions.join-full",PermissionNodes.VIP_JOIN_FULL),
                config.getString("permissions.priority",PermissionNodes.VIP_PRIORITY),
                config.getString("permissions.admin",PermissionNodes.VIP_ADMIN),
                dateTimePattern,
                multiplierPattern
        );
    }

    public int getConfigVersion() {
        return configVersion;
    }

    public String getMessagesFile() {
        return messagesFile;
    }

    public String getMysqlFile() {
        return mysqlFile;
    }

    public String getVipFile() {
        return vipFile;
    }

    public boolean isLuckPermsEnabled() {
        return luckPermsEnabled;
    }

    public boolean isLuckPermsFailOnMissing() {
        return luckPermsFailOnMissing;
    }

    public String getDefaultGroup() {
        return defaultGroup;
    }

    public int getSwitchCooldownSeconds() {
        return switchCooldownSeconds;
    }

    public long getSwitchCooldownMillis() {
        return switchCooldownSeconds * 1000L;
    }

    public int getExpiryCheckIntervalSeconds() {
        return expiryCheckIntervalSeconds;
    }

    public boolean isExpiryNotifyPlayer() {
        return expiryNotifyPlayer;
    }

    public boolean isSyncLuckPermsOnJoin() {
        return syncLuckPermsOnJoin;
    }

    public boolean isShowStatusOnJoin() {
        return showStatusOnJoin;
    }

    public boolean isAutoClaimDailyOnJoin() {
        return autoClaimDailyOnJoin;
    }

    public boolean isDailyRewardEnabled() {
        return dailyRewardEnabled;
    }

    public String getDailyRewardTimeZone() {
        return dailyRewardTimeZone;
    }

    public int getDailyRewardResetHour() {
        return dailyRewardResetHour;
    }

    public String getJoinFullPermission() {
        return joinFullPermission;
    }

    public String getPriorityPermission() {
        return priorityPermission;
    }

    public String getAdminPermission() {
        return adminPermission;
    }

    public String getDateTimePattern() {
        return dateTimePattern;
    }

    public String getMultiplierPattern() {
        return multiplierPattern;
    }
}