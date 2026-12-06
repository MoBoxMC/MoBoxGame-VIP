package org.moboxmc.MoBoxGame.VIP.Config;

import org.moboxmc.MoBoxGame.Lib.Config.Config;
import org.moboxmc.MoBoxGame.Lib.Config.ConfigException;
import org.moboxmc.MoBoxGame.VIP.PermissionNodes;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * VIP 配置键迁移与版本校验。
 *
 * <p>迁移按行处理 YAML 文本，只替换已知旧键并保留注释和未知键，
 * 不重新序列化整份配置。</p>
 */
public final class VipConfigMigration {
    public static final int CURRENT_CONFIG_VERSION = 2;

    private static final Pattern KEY_PATTERN = Pattern.compile(
            "^(\\s*)([A-Za-z][A-Za-z0-9_-]*)(\\s*:)(.*)$");
    private static final Pattern VERSION_PATTERN = Pattern.compile(
            "^(\\s*config-version:\\s*)(\\d+)(.*)$");
    private static final Map<String,String> LEGACY_KEYS = new LinkedHashMap<String,String>();

    static {
        LEGACY_KEYS.put("configVersion","config-version");
        LEGACY_KEYS.put("serverId","server-id");
        LEGACY_KEYS.put("failOnMissing","fail-on-missing");
        LEGACY_KEYS.put("defaultGroup","default-group");
        LEGACY_KEYS.put("checkIntervalSeconds","check-interval-seconds");
        LEGACY_KEYS.put("notifyPlayer","notify-player");
        LEGACY_KEYS.put("syncLuckPerms","sync-luckperms");
        LEGACY_KEYS.put("showStatus","show-status");
        LEGACY_KEYS.put("autoClaimDailyReward","auto-claim-daily-reward");
        LEGACY_KEYS.put("dailyReward","daily-reward");
        LEGACY_KEYS.put("timeZone","time-zone");
        LEGACY_KEYS.put("resetHour","reset-hour");
        LEGACY_KEYS.put("joinFull","join-full");
        LEGACY_KEYS.put("dateTime","date-time");
        LEGACY_KEYS.put("tablePrefix","table-prefix");
        LEGACY_KEYS.put("autoCreateTables","auto-create-tables");
        LEGACY_KEYS.put("maxSize","max-size");
        LEGACY_KEYS.put("borrowTimeoutMillis","borrow-timeout-millis");
        LEGACY_KEYS.put("connectionTimeoutMillis","connection-timeout-millis");
        LEGACY_KEYS.put("socketTimeoutMillis","socket-timeout-millis");
        LEGACY_KEYS.put("useSSL","use-ssl");
        LEGACY_KEYS.put("useUnicode","use-unicode");
        LEGACY_KEYS.put("characterEncoding","character-encoding");
        LEGACY_KEYS.put("serverTimezone","server-timezone");
        LEGACY_KEYS.put("displayName","display-name");
        LEGACY_KEYS.put("queuePriority","queue-priority");
    }

    private VipConfigMigration() {
    }

    /**
     * 将已知旧键迁移为短横线格式，并把配置版本更新到当前版本。
     *
     * @return 文件是否被修改
     */
    public static boolean migrate(Path path) {
        if (path == null) {
            throw new ConfigException("配置迁移路径不能为空");
        }
        if (!Files.exists(path)) {
            return false;
        }
        try {
            List<String> source = Files.readAllLines(path,StandardCharsets.UTF_8);
            List<String> migrated = new ArrayList<String>(source.size());
            boolean changed = false;
            for (String line : source) {
                String converted = convertKey(line);
                String migratedAdmin = convertAdminPermission(converted);
                String versioned = updateVersion(migratedAdmin);
                if (!versioned.equals(line)) {
                    changed = true;
                }
                migrated.add(versioned);
            }
            if (!changed) {
                return false;
            }
            writeAtomically(path,migrated);
            return true;
        } catch (IOException e) {
            throw new ConfigException("迁移配置文件失败：" + path,e);
        }
    }

    private static String convertKey(String line) {
        Matcher matcher = KEY_PATTERN.matcher(line);
        if (!matcher.matches()) {
            return line;
        }
        String convertedKey = LEGACY_KEYS.get(matcher.group(2));
        if (convertedKey == null) {
            return line;
        }
        return matcher.group(1) + convertedKey + matcher.group(3) + matcher.group(4);
    }

    private static String convertAdminPermission(String line) {
        String trimmed = line.trim();
        if (trimmed.startsWith("admin:") && trimmed.contains(PermissionNodes.LEGACY_VIP_ADMIN)) {
            return line.replace(PermissionNodes.LEGACY_VIP_ADMIN,PermissionNodes.VIP_ADMIN);
        }
        return line;
    }

    private static String updateVersion(String line) {
        Matcher matcher = VERSION_PATTERN.matcher(line);
        if (!matcher.matches()) {
            return line;
        }
        return matcher.group(1) + CURRENT_CONFIG_VERSION + matcher.group(3);
    }

    private static void writeAtomically(Path path, List<String> lines) throws IOException {
        Path parent = path.toAbsolutePath().normalize().getParent();
        Path temporary = Files.createTempFile(parent,path.getFileName().toString(),".tmp");
        try {
            Files.write(temporary,lines,StandardCharsets.UTF_8);
            try {
                Files.move(temporary,path,StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary,path,StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /**
     * 校验配置版本，低版本必须在迁移后达到当前版本。
     */
    public static void requireCurrent(Config config, String fileName) {
        int version = config.getInt("config-version",-1);
        if (version < 0) {
            throw new ConfigException(fileName + " 缺少 config-version，拒绝使用无法确认版本的配置");
        }
        if (version < CURRENT_CONFIG_VERSION) {
            throw new ConfigException(fileName + " 配置版本 " + version
                    + " 低于当前版本 " + CURRENT_CONFIG_VERSION + "，自动迁移未完成");
        }
        if (version > CURRENT_CONFIG_VERSION) {
            throw new ConfigException(fileName + " 配置版本 " + version
                    + " 高于当前插件支持的版本 " + CURRENT_CONFIG_VERSION + "，请升级插件");
        }
    }
}