package org.moboxmc.MoBoxGame.VIP.Domain;

import org.moboxmc.MoBoxGame.VIP.API.VipOperationCode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * 玩家 VIP 余额与当前生效等级的纯内存状态。
 *
 * <p>时间消耗只作用于当前生效等级；当前等级耗尽后的溢出时间按等级从低到高
 * 依次扣除其余未耗尽余额。状态本身不访问数据库，事务由持久层负责。</p>
 */
public final class VipAccountState {
    private final UUID uuid;
    private final String username;
    private final int activeLevel;
    private final Map<Integer,Balance> balances;
    private final long lastSwitchAt;
    private final long lastAccountedAt;
    private final long updatedAt;

    public VipAccountState(UUID uuid, String username, int activeLevel,
                           Map<Integer,Balance> balances, long lastSwitchAt,
                           long lastAccountedAt, long updatedAt) {
        this.uuid = uuid;
        this.username = username == null ? "" : username;
        Map<Integer,Balance> copy = new TreeMap<Integer,Balance>();
        if (balances != null) {
            for (Map.Entry<Integer,Balance> entry : balances.entrySet()) {
                Balance balance = entry.getValue();
                if (balance != null && balance.getLevel() > 0 && balance.getRemainingMillis() > 0L) {
                    copy.put(Integer.valueOf(balance.getLevel()),balance);
                }
            }
        }
        this.balances = Collections.unmodifiableMap(copy);
        this.activeLevel = this.balances.containsKey(Integer.valueOf(activeLevel)) ? activeLevel : 0;
        this.lastSwitchAt = Math.max(0L,lastSwitchAt);
        this.lastAccountedAt = Math.max(0L,lastAccountedAt);
        this.updatedAt = Math.max(0L,updatedAt);
    }

    public static VipAccountState empty(UUID uuid, String username, long now) {
        return new VipAccountState(uuid,username,0,Collections.<Integer,Balance>emptyMap(),
                0L,now,now);
    }

    /**
     * 测试和迁移辅助工厂；余额均为当前快照时刻的正剩余时长。
     */
    public static VipAccountState of(UUID uuid, String username, int activeLevel,
                                      Map<Integer,Long> remainingByLevel, long lastSwitchAt,
                                      long lastAccountedAt, long updatedAt) {
        Map<Integer,Balance> balances = new TreeMap<Integer,Balance>();
        if (remainingByLevel != null) {
            for (Map.Entry<Integer,Long> entry : remainingByLevel.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) {
                    continue;
                }
                long remaining = entry.getValue().longValue();
                if (entry.getKey().intValue() > 0 && remaining > 0L) {
                    balances.put(entry.getKey(),new Balance(entry.getKey().intValue(),remaining,
                            "","",updatedAt));
                }
            }
        }
        return new VipAccountState(uuid,username,activeLevel,balances,lastSwitchAt,
                lastAccountedAt,updatedAt);
    }
    public UUID getUuid() {
        return uuid;
    }

    public String getUsername() {
        return username;
    }

    public int getActiveLevel() {
        return activeLevel;
    }

    public Map<Integer,Balance> getBalances() {
        return balances;
    }

    public Map<Integer,Long> getRemainingByLevel() {
        Map<Integer,Long> result = new LinkedHashMap<Integer,Long>();
        for (Map.Entry<Integer,Balance> entry : balances.entrySet()) {
            result.put(entry.getKey(),Long.valueOf(entry.getValue().getRemainingMillis()));
        }
        return Collections.unmodifiableMap(result);
    }

    public long getRemaining(int level) {
        Balance balance = balances.get(Integer.valueOf(level));
        return balance == null ? 0L : balance.getRemainingMillis();
    }

    public Balance getActiveBalance() {
        return balances.get(Integer.valueOf(activeLevel));
    }

    public long getLastSwitchAt() {
        return lastSwitchAt;
    }

    public long getLastAccountedAt() {
        return lastAccountedAt;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public long getCooldownRemainingMillis(long now, long cooldownMillis) {
        if (lastSwitchAt <= 0L || cooldownMillis <= 0L) {
            return 0L;
        }
        if (lastSwitchAt > now) {
            return cooldownMillis;
        }
        long elapsed = now - lastSwitchAt;
        return elapsed >= cooldownMillis ? 0L : cooldownMillis - elapsed;
    }

    public long getNextSwitchAt(long now, long cooldownMillis) {
        long remaining = getCooldownRemainingMillis(now,cooldownMillis);
        if (remaining <= 0L) {
            return 0L;
        }
        return saturatedAdd(now,remaining);
    }

    /**
     * 按经过时间结算余额。
     *
     * <p>若从未手动切换且当前等级不是仍有余量的最高 VIP 等级，则只把当前等级校正为
     * 最高可用等级并推进结算时间，不扣余额、不写冷却；手动切换过且当前等级仍有余额时
     * 保持用户选择。正常结算时先扣除当前等级，耗尽后用溢出时间按等级从低到高依次扣除，
     * 最后在当前等级为空时选择仍有余量的最高 VIP 等级。</p>
     */
    public VipAccountState settle(long now) {
        long effectiveNow = Math.max(now,lastAccountedAt);
        Map<Integer,Balance> next = copyBalances(balances);
        int selected = activeLevel;
        int highest = highestLevelWithBalance(next);
        boolean manualSelection = lastSwitchAt > 0L;
        boolean activeValid = selected > 0 && next.containsKey(Integer.valueOf(selected));
        if (!activeValid || (!manualSelection && selected != highest)) {
            return new VipAccountState(uuid,username,highest,next,lastSwitchAt,
                    effectiveNow,Math.max(updatedAt,effectiveNow));
        }
        if (effectiveNow <= lastAccountedAt) {
            return this;
        }

        long overflow = effectiveNow - lastAccountedAt;
        Balance current = next.get(Integer.valueOf(selected));
        if (current.getRemainingMillis() > overflow) {
            next.put(Integer.valueOf(selected),current.withRemaining(
                    current.getRemainingMillis() - overflow,effectiveNow));
            return new VipAccountState(uuid,username,selected,next,lastSwitchAt,
                    effectiveNow,effectiveNow);
        }

        overflow -= current.getRemainingMillis();
        next.remove(Integer.valueOf(selected));
        selected = 0;

        if (overflow > 0L) {
            List<Integer> ascending = new ArrayList<Integer>(next.keySet());
            Collections.sort(ascending);
            for (Integer level : ascending) {
                if (overflow <= 0L) {
                    break;
                }
                Balance balance = next.get(level);
                if (balance.getRemainingMillis() > overflow) {
                    next.put(level,balance.withRemaining(
                            balance.getRemainingMillis() - overflow,effectiveNow));
                    overflow = 0L;
                } else {
                    overflow -= balance.getRemainingMillis();
                    next.remove(level);
                }
            }
        }

        if (selected == 0) {
            selected = highestLevelWithBalance(next);
        }
        return new VipAccountState(uuid,username,selected,next,lastSwitchAt,
                effectiveNow,effectiveNow);
    }

    public VipAccountState grant(int level, long durationMillis, long now,
                                 String source, String operator) {
        if (level <= 0 || durationMillis <= 0L) {
            throw new IllegalArgumentException("VIP 等级和增加时长必须大于 0");
        }
        boolean noActiveBefore = activeLevel <= 0 || !balances.containsKey(Integer.valueOf(activeLevel));
        VipAccountState base = settle(now);
        long clock = Math.max(now,base.getLastAccountedAt());
        Map<Integer,Balance> next = copyBalances(base.getBalances());
        long updated = safeAdd(base.getRemaining(level),durationMillis);
        next.put(Integer.valueOf(level),new Balance(level,updated,
                safeSource(source),safeSource(operator),clock));
        int active = noActiveBefore ? highestLevelWithBalance(next) : base.getActiveLevel();
        if (active <= 0) {
            active = highestLevelWithBalance(next);
        }
        return new VipAccountState(uuid,username,active,next,base.getLastSwitchAt(),
                clock,clock);
    }

    public VipAccountState setRemaining(int level, long remainingMillis, long now,
                                        String source, String operator) {
        if (level <= 0 || remainingMillis < 0L) {
            throw new IllegalArgumentException("VIP 等级和剩余时长无效");
        }
        boolean noActiveBefore = activeLevel <= 0 || !balances.containsKey(Integer.valueOf(activeLevel));
        VipAccountState base = settle(now);
        long clock = Math.max(now,base.getLastAccountedAt());
        Map<Integer,Balance> next = copyBalances(base.getBalances());
        if (remainingMillis == 0L) {
            next.remove(Integer.valueOf(level));
        } else {
            next.put(Integer.valueOf(level),new Balance(level,remainingMillis,
                    safeSource(source),safeSource(operator),clock));
        }
        int active = noActiveBefore ? highestLevelWithBalance(next) : base.getActiveLevel();
        if (active <= 0 || !next.containsKey(Integer.valueOf(active))) {
            active = highestLevelWithBalance(next);
        }
        return new VipAccountState(uuid,username,active,next,base.getLastSwitchAt(),
                clock,clock);
    }

    public VipAccountState extend(long durationMillis, long now,
                                  String source, String operator) {
        if (durationMillis <= 0L) {
            throw new IllegalArgumentException("VIP 延长时间必须大于 0");
        }
        VipAccountState base = settle(now);
        if (base.getActiveLevel() <= 0) {
            return null;
        }
        return base.grant(base.getActiveLevel(),durationMillis,now,source,operator);
    }

    public VipAccountState revoke(long now, String source, String operator) {
        VipAccountState base = settle(now);
        if (base.getActiveLevel() <= 0) {
            return base;
        }
        long clock = Math.max(now,base.getLastAccountedAt());
        Map<Integer,Balance> next = copyBalances(base.getBalances());
        next.remove(Integer.valueOf(base.getActiveLevel()));
        int active = highestLevelWithBalance(next);
        return new VipAccountState(uuid,username,active,next,base.getLastSwitchAt(),
                clock,clock);
    }

    public VipAccountState revokeLevel(int level, long now, String source, String operator) {
        VipAccountState base = settle(now);
        Map<Integer,Balance> next = copyBalances(base.getBalances());
        Balance removed = next.remove(Integer.valueOf(level));
        if (removed == null) {
            return base;
        }
        long clock = Math.max(now,base.getLastAccountedAt());
        int active = base.getActiveLevel();
        if (active == level || active <= 0 || !next.containsKey(Integer.valueOf(active))) {
            active = highestLevelWithBalance(next);
        }
        return new VipAccountState(uuid,username,active,next,base.getLastSwitchAt(),
                clock,clock);
    }

    public SwitchResult switchActive(int targetLevel, long now, long cooldownMillis) {
        VipAccountState base = settle(now);
        long clock = Math.max(now,base.getLastAccountedAt());
        long currentCooldown = base.getCooldownRemainingMillis(clock,cooldownMillis);
        long currentNextSwitchAt = base.getNextSwitchAt(clock,cooldownMillis);
        if (targetLevel <= 0 || !base.getBalances().containsKey(Integer.valueOf(targetLevel))) {
            return new SwitchResult(VipOperationCode.TARGET_NOT_OWNED,base,
                    currentCooldown,currentNextSwitchAt);
        }
        if (base.getActiveLevel() == targetLevel) {
            return new SwitchResult(VipOperationCode.ALREADY_ACTIVE,base,
                    currentCooldown,currentNextSwitchAt);
        }
        if (currentCooldown > 0L) {
            return new SwitchResult(VipOperationCode.SWITCH_COOLDOWN,base,
                    currentCooldown,currentNextSwitchAt);
        }
        VipAccountState switched = new VipAccountState(uuid,username,targetLevel,base.getBalances(),
                clock,clock,clock);
        long nextCooldown = cooldownMillis > 0L ? cooldownMillis : 0L;
        return new SwitchResult(VipOperationCode.SUCCESS,switched,nextCooldown,
                switched.getNextSwitchAt(clock,cooldownMillis));
    }

    private static Map<Integer,Balance> copyBalances(Map<Integer,Balance> source) {
        Map<Integer,Balance> result = new TreeMap<Integer,Balance>();
        if (source != null) {
            result.putAll(source);
        }
        return result;
    }

    private static int highestLevelWithBalance(Map<Integer,Balance> balances) {
        int selected = 0;
        for (Map.Entry<Integer,Balance> entry : balances.entrySet()) {
            Balance balance = entry.getValue();
            if (balance.getRemainingMillis() > 0L && balance.getLevel() > selected) {
                selected = balance.getLevel();
            }
        }
        return selected;
    }

    private static long safeAdd(long left, long right) {
        try {
            return Math.addExact(left,right);
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("VIP 剩余时长溢出",e);
        }
    }

    private static long saturatedAdd(long left, long right) {
        if (right > 0L && left > Long.MAX_VALUE - right) {
            return Long.MAX_VALUE;
        }
        return left + right;
    }

    private static String safeSource(String value) {
        if (value == null) {
            return "";
        }
        return value.length() > 64 ? value.substring(0,64) : value;
    }

    /**
     * 单个等级的剩余时长与来源信息。
     */
    public static final class Balance {
        private final int level;
        private final long remainingMillis;
        private final String source;
        private final String operator;
        private final long updatedAt;

        public Balance(int level, long remainingMillis, String source, String operator, long updatedAt) {
            this.level = level;
            this.remainingMillis = Math.max(0L,remainingMillis);
            this.source = safeSource(source);
            this.operator = safeSource(operator);
            this.updatedAt = updatedAt;
        }

        public int getLevel() {
            return level;
        }

        public long getRemainingMillis() {
            return remainingMillis;
        }

        public String getSource() {
            return source;
        }

        public String getOperator() {
            return operator;
        }

        public long getUpdatedAt() {
            return updatedAt;
        }

        Balance withRemaining(long newRemainingMillis, long newUpdatedAt) {
            return new Balance(level,newRemainingMillis,source,operator,newUpdatedAt);
        }
    }

    /**
     * 手动切换结果；冷却与状态一起返回，失败时状态保持未提交。
     */
    public static final class SwitchResult {
        private final VipOperationCode code;
        private final VipAccountState state;
        private final long cooldownRemainingMillis;
        private final long nextSwitchAt;

        public SwitchResult(VipOperationCode code, VipAccountState state,
                            long cooldownRemainingMillis, long nextSwitchAt) {
            this.code = code;
            this.state = state;
            this.cooldownRemainingMillis = Math.max(0L,cooldownRemainingMillis);
            this.nextSwitchAt = Math.max(0L,nextSwitchAt);
        }

        public VipOperationCode getCode() {
            return code;
        }

        public VipAccountState getState() {
            return state;
        }

        public long getCooldownRemainingMillis() {
            return cooldownRemainingMillis;
        }

        public long getNextSwitchAt() {
            return nextSwitchAt;
        }

        public boolean isSuccess() {
            return code == VipOperationCode.SUCCESS;
        }
    }
}
