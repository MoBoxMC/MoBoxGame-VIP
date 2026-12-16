package org.moboxmc.MoBoxGame.VIP.Domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * 旧 mg_vip_grant 到期时间数据到新剩余时长模型的幂等迁移规划。
 *
 * <p>旧表同一玩家同等级若出现多条记录，剩余时长按等级求和；已过期记录按 0 处理。
 * 只要新账户表已存在该玩家，就视为已迁移，不再次导入旧权益。</p>
 */
public final class VipLegacyMigration {
    private VipLegacyMigration() {
    }

    public static Map<UUID,VipAccountState> plan(Set<UUID> existingAccounts,
                                                  Map<UUID,PlayerLegacyData> legacyData,
                                                  long now) {
        if (legacyData == null || legacyData.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<UUID,VipAccountState> result = new LinkedHashMap<UUID,VipAccountState>();
        for (Map.Entry<UUID,PlayerLegacyData> entry : legacyData.entrySet()) {
            UUID uuid = entry.getKey();
            if (uuid == null || (existingAccounts != null && existingAccounts.contains(uuid))) {
                continue;
            }
            PlayerLegacyData data = entry.getValue();
            if (data == null) {
                continue;
            }
            Map<Integer,Long> remaining = new TreeMap<Integer,Long>();
            for (Map.Entry<Integer,List<Long>> levelEntry : data.getExpiresAtByLevel().entrySet()) {
                if (levelEntry.getKey() == null || levelEntry.getKey().intValue() <= 0
                        || levelEntry.getValue() == null) {
                    continue;
                }
                long total = 0L;
                for (Long expiresAt : levelEntry.getValue()) {
                    if (expiresAt == null || expiresAt.longValue() <= now) {
                        continue;
                    }
                    total = safeAdd(total,expiresAt.longValue() - now);
                }
                if (total > 0L) {
                    remaining.put(levelEntry.getKey(),Long.valueOf(total));
                }
            }
            if (remaining.isEmpty()) {
                continue;
            }
            VipAccountState initial = VipAccountState.of(uuid,data.getUsername(),0,remaining,
                    0L,now,now).settle(now);
            if (initial.getActiveLevel() > 0) {
                result.put(uuid,initial);
            }
        }
        return Collections.unmodifiableMap(result);
    }

    private static long safeAdd(long left, long right) {
        try {
            return Math.addExact(left,right);
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("旧 VIP 数据剩余时长溢出",e);
        }
    }

    /**
     * 旧表查询结果的按玩家聚合容器。
     */
    public static final class PlayerLegacyData {
        private String username = "";
        private final Map<Integer,List<Long>> expiresAtByLevel = new TreeMap<Integer,List<Long>>();

        public void addGrant(int level, long expiresAt, String username) {
            if (level <= 0) {
                return;
            }
            if (username != null && !username.trim().isEmpty()) {
                this.username = username.trim();
            }
            List<Long> values = expiresAtByLevel.get(Integer.valueOf(level));
            if (values == null) {
                values = new ArrayList<Long>();
                expiresAtByLevel.put(Integer.valueOf(level),values);
            }
            values.add(Long.valueOf(expiresAt));
        }

        public String getUsername() {
            return username;
        }

        public Map<Integer,List<Long>> getExpiresAtByLevel() {
            return Collections.unmodifiableMap(expiresAtByLevel);
        }
    }
}
