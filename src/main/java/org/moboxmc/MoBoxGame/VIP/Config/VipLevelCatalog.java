package org.moboxmc.MoBoxGame.VIP.Config;

import org.moboxmc.MoBoxGame.Lib.Config.Config;
import org.moboxmc.MoBoxGame.Lib.Config.MapConfig;
import org.moboxmc.MoBoxGame.VIP.API.VipLevel;
import org.moboxmc.MoBoxGame.VIP.PermissionNodes;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * vip.yml 等级定义目录。
 */
public final class VipLevelCatalog {
    private final Map<Integer,VipLevel> levels;
    private final Set<String> managedGroups;
    private final int maxLevel;

    private VipLevelCatalog(Map<Integer,VipLevel> levels, Set<String> managedGroups, int maxLevel) {
        this.levels = Collections.unmodifiableMap(levels);
        this.managedGroups = Collections.unmodifiableSet(managedGroups);
        this.maxLevel = maxLevel;
    }

    public static VipLevelCatalog fromConfig(Config vipConfig) {
        Object rawLevels = vipConfig.get("levels");
        if (!(rawLevels instanceof Map)) {
            throw new IllegalArgumentException("vip.yml 缺少 levels 映射");
        }
        Map<Integer,VipLevel> parsed = new LinkedHashMap<Integer,VipLevel>();
        Set<String> groups = new LinkedHashSet<String>();
        Map<?,?> levelMap = (Map<?,?>) rawLevels;
        for (Map.Entry<?,?> entry : levelMap.entrySet()) {
            int levelNumber;
            try {
                levelNumber = Integer.parseInt(String.valueOf(entry.getKey()));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("vip.yml 等级键必须是正整数：" + entry.getKey());
            }
            if (levelNumber <= 0) {
                throw new IllegalArgumentException("vip.yml 等级必须大于 0：" + levelNumber);
            }
            if (!(entry.getValue() instanceof Map)) {
                throw new IllegalArgumentException("vip.yml 等级节点必须是映射：" + levelNumber);
            }
            Config section = new MapConfig(toStringMap((Map<?,?>) entry.getValue()));
            String key = section.getString("key","level_" + levelNumber).trim();
            String displayName = section.getString("display-name","VIP " + levelNumber);
            String group = section.getString("group","vip_" + key).trim();
            double multiplier = parseDouble(section.get("multiplier"),1.0D);
            int priority = section.getInt("queue-priority",levelNumber * 10);
            String permission = section.getString("permission",PermissionNodes.vipLevel(key)).trim();
            boolean joinFull = section.getBoolean("join-full",false);
            if (key.isEmpty() || group.isEmpty()) {
                throw new IllegalArgumentException("vip.yml 等级 " + levelNumber + " 的 key/group 不能为空");
            }
            if (multiplier < 1.0D) {
                throw new IllegalArgumentException("vip.yml 等级 " + levelNumber + " 的 multiplier 不能小于 1.0");
            }
            if (priority < 0) {
                throw new IllegalArgumentException("vip.yml 等级 " + levelNumber + " 的 queuePriority 不能小于 0");
            }
            String rewardKey = section.getString("daily.key","vip_level_" + levelNumber);
            List<String> commands = section.getStringList("daily.commands");
            List<String> messages = section.getStringList("daily.messages");
            VipLevel level = new VipLevel(levelNumber,key,displayName,group,multiplier,priority,
                    permission,joinFull,rewardKey,commands,messages);
            parsed.put(levelNumber,level);
            groups.add(group.toLowerCase(Locale.ROOT));
        }
        if (parsed.isEmpty()) {
            throw new IllegalArgumentException("vip.yml 至少需要定义一个 VIP 等级");
        }
        int maxLevel = 0;
        for (Integer level : parsed.keySet()) {
            if (level.intValue() > maxLevel) {
                maxLevel = level.intValue();
            }
        }
        return new VipLevelCatalog(parsed,groups,maxLevel);
    }

    private static Map<String,Object> toStringMap(Map<?,?> source) {
        Map<String,Object> result = new LinkedHashMap<String,Object>();
        for (Map.Entry<?,?> entry : source.entrySet()) {
            Object value = entry.getValue();
            if (value instanceof Map) {
                value = toStringMap((Map<?,?>) value);
            }
            result.put(String.valueOf(entry.getKey()),value);
        }
        return result;
    }

    private static double parseDouble(Object value, double defaultValue) {
        if (value instanceof Number) {
            return ((Number) value).doubleValue();
        }
        if (value != null) {
            try {
                return Double.parseDouble(String.valueOf(value));
            } catch (NumberFormatException ignored) {
                return defaultValue;
            }
        }
        return defaultValue;
    }

    public VipLevel get(int level) {
        return levels.get(Integer.valueOf(level));
    }

    public Map<Integer,VipLevel> getLevels() {
        return levels;
    }

    public Set<String> getManagedGroups() {
        return managedGroups;
    }

    public int getMaxLevel() {
        return maxLevel;
    }

    public List<VipLevel> asList() {
        return Collections.unmodifiableList(new ArrayList<VipLevel>(levels.values()));
    }
}