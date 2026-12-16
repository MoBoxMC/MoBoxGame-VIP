package org.moboxmc.MoBoxGame.VIP.Domain;

import org.junit.Test;
import org.moboxmc.MoBoxGame.VIP.API.VipOperationCode;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VipAccountStateTest {
    private static final long HOUR = 60L * 60L * 1000L;
    private static final long DAY = 24L * HOUR;
    private static final long COOLDOWN = 3600L * 1000L;
    private final UUID uuid = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Test
    public void svipRunsOutAfterSevenDaysAndVipAutoBecomesActive() {
        VipAccountState state = state(3,1000L,map(1L,3L * DAY,3L,7L * DAY));

        VipAccountState settled = state.settle(1000L + 7L * DAY);

        assertEquals(1,settled.getActiveLevel());
        assertEquals(3L * DAY,settled.getRemaining(1));
        assertEquals(0L,settled.getRemaining(3));
        assertEquals(1000L + 7L * DAY,settled.getLastAccountedAt());
    }

    @Test
    public void offlineEightDaysOverflowsIntoLowestTier() {
        VipAccountState state = state(3,1000L,map(1L,3L * DAY,3L,7L * DAY));

        VipAccountState settled = state.settle(1000L + 8L * DAY);

        assertEquals(1,settled.getActiveLevel());
        assertEquals(2L * DAY,settled.getRemaining(1));
        assertEquals(0L,settled.getRemaining(3));
    }

    @Test
    public void overflowConsumesRemainingLevelsFromLowToHigh() {
        VipAccountState state = state(4,1000L,map(
                1L,12L * HOUR,
                2L,2L * DAY,
                3L,2L * DAY,
                4L,2L * DAY));

        VipAccountState settled = state.settle(1000L + 3L * DAY);

        assertEquals(0L,settled.getRemaining(1));
        assertEquals(36L * HOUR,settled.getRemaining(2));
        assertEquals(2L * DAY,settled.getRemaining(3));
        assertEquals(0L,settled.getRemaining(4));
        assertEquals(3,settled.getActiveLevel());
    }

    @Test
    public void autoFallbackDoesNotResetManualSwitchCooldown() {
        VipAccountState state = VipAccountState.of(uuid,"player",3,map(1L,5L * DAY,3L,DAY),
                1000L,1000L,1000L).settle(1000L + DAY);

        assertEquals(1,state.getActiveLevel());
        assertEquals(1000L,state.getLastSwitchAt());
        assertEquals(9L * DAY,state.getCooldownRemainingMillis(1000L + DAY,10L * DAY));
    }

    @Test
    public void noActiveLevelAutoSelectsHighestTierWithoutConsumingElapsedTime() {
        VipAccountState state = VipAccountState.of(uuid,"player",0,map(1L,100L * DAY,5L,DAY),
                0L,1000L,1000L).settle(1000L + 2L * DAY);

        assertEquals(5,state.getActiveLevel());
        assertEquals(100L * DAY,state.getRemaining(1));
        assertEquals(DAY,state.getRemaining(5));
        assertEquals(1000L + 2L * DAY,state.getLastAccountedAt());
    }

    @Test
    public void neverSwitchedLegacyActiveSelfHealsToHighestTierWithoutDeduction() {
        long start = 1000L;
        VipAccountState legacy = VipAccountState.of(uuid,"player",1,
                map(1L,DAY,2L,2L * DAY,3L,3L * DAY,4L,4L * DAY),0L,start,start);

        VipAccountState healed = legacy.settle(start + DAY);

        assertEquals(4,healed.getActiveLevel());
        assertEquals(DAY,healed.getRemaining(1));
        assertEquals(2L * DAY,healed.getRemaining(2));
        assertEquals(3L * DAY,healed.getRemaining(3));
        assertEquals(4L * DAY,healed.getRemaining(4));
        assertEquals(0L,healed.getLastSwitchAt());
        assertEquals(start + DAY,healed.getLastAccountedAt());
    }

    @Test
    public void manualSwitchSelectionDoesNotAutoPromoteToHigherTier() {
        VipAccountState manual = VipAccountState.of(uuid,"player",1,
                map(1L,10L * DAY,2L,DAY,4L,4L * DAY),5000L,5000L,5000L);

        VipAccountState settled = manual.settle(5000L + DAY);

        assertEquals(1,settled.getActiveLevel());
        assertEquals(9L * DAY,settled.getRemaining(1));
        assertEquals(DAY,settled.getRemaining(2));
        assertEquals(4L * DAY,settled.getRemaining(4));
        assertEquals(5000L,settled.getLastSwitchAt());
    }

    @Test
    public void fallbackChoosesMvpOverMuchLongerVipBalance() {
        VipAccountState state = VipAccountState.of(uuid,"player",3,
                map(1L,100L * DAY,3L,DAY,5L,DAY),1000L,1000L,1000L).settle(1000L + DAY);

        assertEquals(0L,state.getRemaining(3));
        assertEquals(100L * DAY,state.getRemaining(1));
        assertEquals(DAY,state.getRemaining(5));
        assertEquals(5,state.getActiveLevel());
    }
    @Test
    public void manualSwitchEnforcesOwnershipAndCooldown() {
        long baseTime = 1000L + COOLDOWN;
        VipAccountState base = VipAccountState.of(uuid,"player",1,map(1L,3L * DAY,2L,5L * DAY),
                1000L,baseTime,baseTime).settle(baseTime);

        VipAccountState.SwitchResult success = base.switchActive(2,baseTime,COOLDOWN);
        assertEquals(VipOperationCode.SUCCESS,success.getCode());
        assertEquals(2,success.getState().getActiveLevel());
        assertEquals(baseTime,success.getState().getLastSwitchAt());
        assertEquals(COOLDOWN,success.getCooldownRemainingMillis());
        assertEquals(baseTime + COOLDOWN,success.getNextSwitchAt());
        assertEquals(3L * DAY,success.getState().getRemaining(1));
        assertEquals(5L * DAY,success.getState().getRemaining(2));

        VipAccountState.SwitchResult cooling = success.getState().switchActive(1,baseTime + 1000L,COOLDOWN);
        assertEquals(VipOperationCode.SWITCH_COOLDOWN,cooling.getCode());
        assertEquals(COOLDOWN - 1000L,cooling.getCooldownRemainingMillis());
        assertEquals(2,cooling.getState().getActiveLevel());

        VipAccountState.SwitchResult notOwned = success.getState().switchActive(4,
                baseTime + COOLDOWN,COOLDOWN);
        assertEquals(VipOperationCode.TARGET_NOT_OWNED,notOwned.getCode());
        assertEquals(2,notOwned.getState().getActiveLevel());

        VipAccountState.SwitchResult already = success.getState().switchActive(2,baseTime + 1000L,COOLDOWN);
        assertEquals(VipOperationCode.ALREADY_ACTIVE,already.getCode());
        assertEquals(2,already.getState().getActiveLevel());

        VipAccountState.SwitchResult later = success.getState().switchActive(1,
                baseTime + COOLDOWN,COOLDOWN);
        assertEquals(VipOperationCode.SUCCESS,later.getCode());
        assertEquals(1,later.getState().getActiveLevel());
        assertEquals(baseTime + COOLDOWN,later.getState().getLastSwitchAt());
    }

    @Test
    public void setRemainingReplacesTargetAndReselectsAfterClearingActive() {
        VipAccountState base = VipAccountState.of(uuid,"player",2,map(1L,3L * DAY,2L,5L * DAY),
                0L,1000L,1000L);

        VipAccountState cleared = base.setRemaining(2,0L,1000L,"admin","console");
        assertEquals(1,cleared.getActiveLevel());
        assertEquals(0L,cleared.getRemaining(2));

        VipAccountState addedHigher = cleared.setRemaining(3,4L * DAY,1000L,"admin","console");
        assertEquals(1,addedHigher.getActiveLevel());
        assertEquals(4L * DAY,addedHigher.getRemaining(3));

        VipAccountState reselected = addedHigher.setRemaining(1,0L,1000L,"admin","console");
        assertEquals(3,reselected.getActiveLevel());
        assertEquals(4L * DAY,reselected.getRemaining(3));
    }

    @Test
    public void grantAccumulatesTargetAndAutoSelectsWhenEmpty() {
        VipAccountState empty = VipAccountState.empty(uuid,"player",1000L);
        VipAccountState level2 = empty.grant(2,5L * DAY,1000L,"shop","console");
        assertEquals(2,level2.getActiveLevel());
        assertEquals(5L * DAY,level2.getRemaining(2));

        VipAccountState withLevel1 = level2.grant(1,3L * DAY,1000L,"shop","console");
        assertEquals(2,withLevel1.getActiveLevel());
        assertEquals(3L * DAY,withLevel1.getRemaining(1));
        assertEquals(5L * DAY,withLevel1.getRemaining(2));

        VipAccountState extendedLevel1 = withLevel1.grant(1,2L * DAY,1000L,"shop","console");
        assertEquals(5L * DAY,extendedLevel1.getRemaining(1));
        assertEquals(5L * DAY,extendedLevel1.getRemaining(2));
        assertEquals(2,extendedLevel1.getActiveLevel());

        VipAccountState extendedActive = extendedLevel1.extend(2L * DAY,1000L,"admin","console");
        assertEquals(5L * DAY,extendedActive.getRemaining(1));
        assertEquals(7L * DAY,extendedActive.getRemaining(2));
        assertEquals(2,extendedActive.getActiveLevel());
    }

    @Test
    public void revokeAndRevokeLevelReselectHighestRemainingTier() {
        VipAccountState base = VipAccountState.of(uuid,"player",2,
                map(1L,100L * DAY,2L,DAY,3L,DAY,4L,DAY,5L,DAY),1000L,1000L,1000L);

        VipAccountState revokedActive = base.revoke(1000L,"admin","console");
        assertEquals(5,revokedActive.getActiveLevel());
        assertEquals(0L,revokedActive.getRemaining(2));

        VipAccountState revokedNonActive = revokedActive.revokeLevel(3,1000L,"admin","console");
        assertEquals(5,revokedNonActive.getActiveLevel());
        assertEquals(0L,revokedNonActive.getRemaining(3));

        VipAccountState revokedCurrent = revokedNonActive.revokeLevel(5,1000L,"admin","console");
        assertEquals(4,revokedCurrent.getActiveLevel());
        assertEquals(DAY,revokedCurrent.getRemaining(4));
    }

    @Test
    public void concurrentSettlementOfSameSnapshotDoesNotDoubleCharge() throws Exception {
        final VipAccountState initial = state(1,0L,map(1L,10L * DAY));
        final AtomicReference<VipAccountState> shared = new AtomicReference<VipAccountState>(initial);
        final int workers = 8;
        final CountDownLatch ready = new CountDownLatch(workers);
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch done = new CountDownLatch(workers);
        ExecutorService executor = Executors.newFixedThreadPool(workers);
        try {
            for (int i = 0; i < workers; i++) {
                executor.execute(new Runnable() {
                    @Override public void run() {
                        ready.countDown();
                        try {
                            start.await(5L,TimeUnit.SECONDS);
                            shared.updateAndGet(new java.util.function.UnaryOperator<VipAccountState>() {
                                @Override public VipAccountState apply(VipAccountState state) {
                                    return state.settle(DAY);
                                }
                            });
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        } finally {
                            done.countDown();
                        }
                    }
                });
            }
            assertTrue(ready.await(5L,TimeUnit.SECONDS));
            start.countDown();
            assertTrue(done.await(5L,TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
        assertEquals(9L * DAY,shared.get().getRemaining(1));
        assertEquals(DAY,shared.get().getLastAccountedAt());
        assertFalse(shared.get().getRemaining(1) < 9L * DAY);
    }

    private VipAccountState state(int activeLevel, long accountedAt, Map<Integer,Long> balances) {
        return VipAccountState.of(uuid,"player",activeLevel,balances,0L,accountedAt,accountedAt);
    }

    private Map<Integer,Long> map(long... values) {
        Map<Integer,Long> result = new LinkedHashMap<Integer,Long>();
        for (int i = 0; i + 1 < values.length; i += 2) {
            result.put(Integer.valueOf((int) values[i]),Long.valueOf(values[i + 1]));
        }
        return result;
    }
}
