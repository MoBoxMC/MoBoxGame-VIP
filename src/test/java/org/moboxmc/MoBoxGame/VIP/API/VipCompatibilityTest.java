package org.moboxmc.MoBoxGame.VIP.API;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VipCompatibilityTest {
    private static final long HOUR = 60L * 60L * 1000L;
    private static final long DAY = 24L * HOUR;
    private final UUID uuid = UUID.fromString("00000000-0000-0000-0000-000000000003");

    @Test
    public void apiVersionAdvancesToThree() {
        assertEquals("3",VipApi.API_VERSION);
        assertEquals(6,VipApi.DEFAULT_LEVEL_COUNT);
    }

    @Test
    @SuppressWarnings("deprecation")
    public void legacyVipStatusGettersProjectCurrentActiveRemaining() {
        long now = 10_000L;
        VipStatus status = new VipStatus(uuid,"player",3,now + 2L * HOUR,now);

        assertEquals(3,status.getActiveLevel());
        assertEquals(3,status.getLevel());
        assertEquals(2L * HOUR,status.getRemainingMillis(now));
        assertEquals(HOUR,status.getRemainingMillis(now + HOUR));
        assertTrue(status.isActive(now + HOUR));
        assertEquals(now + 2L * HOUR,status.getExpiresAt());
        assertEquals(0L,status.getRemainingMillis(now + 3L * HOUR));
        assertFalse(status.isActive(now + 3L * HOUR));
    }

    @Test
    public void vipStatusOnlyConsumesActiveLevelAndExposesCooldown() {
        long now = 100_000L;
        Map<Integer,Long> balances = new LinkedHashMap<Integer,Long>();
        balances.put(Integer.valueOf(1),Long.valueOf(3L * DAY));
        balances.put(Integer.valueOf(2),Long.valueOf(5L * DAY));
        VipStatus status = new VipStatus(uuid,"player",2,balances,
                now - 30L * 60L * 1000L,now + 30L * 60L * 1000L,now,now);

        assertEquals(2,status.getActiveLevel());
        assertEquals(5L * DAY,status.getActiveRemainingMillis());
        assertEquals(3L * DAY,status.getRemainingMillis(1,now + DAY));
        assertEquals(4L * DAY,status.getRemainingMillis(2,now + DAY));
        assertEquals(30L * 60L * 1000L,status.getCooldownRemainingMillis(now));
        assertEquals(now + 30L * 60L * 1000L,status.getNextSwitchAt());
    }

    @Test
    @SuppressWarnings("deprecation")
    public void legacyVipGrantUsesRemainingCoreAndKeepsProjectionGetters() {
        long now = 20_000L;
        VipGrant grant = new VipGrant(uuid,2,now + 2L * HOUR,"legacy",now);

        assertEquals(2,grant.getLevel());
        assertEquals(2L * HOUR,grant.getRemainingMillis());
        assertEquals(2L * HOUR,grant.getRemainingMillis(now));
        assertEquals(HOUR,grant.getRemainingMillis(now + HOUR));
        assertEquals(now + 2L * HOUR,grant.getExpiresAt());
        assertTrue(grant.isActive(now + HOUR));
        assertFalse(grant.isActive(now + 3L * HOUR));
    }

    @Test
    public void frozenVipGrantDoesNotDecayWithTime() {
        long now = 30_000L;
        VipGrant grant = new VipGrant(uuid,1,2L * HOUR,"shop",now - HOUR,now,false);

        assertEquals(2L * HOUR,grant.getRemainingMillis(now + 5L * HOUR));
        assertEquals(now + 2L * HOUR,grant.getExpiresAt());
    }

    @Test
    public void switchResultCarriesCooldownRemaining() {
        VipStatus status = VipStatus.empty(uuid,"player");
        long cooldown = 20L * 60L * 1000L;
        VipOperationResult result = VipOperationResult.failure(
                VipOperationCode.SWITCH_COOLDOWN,status,"切换冷却中",cooldown,100_000L + cooldown);

        assertEquals(VipOperationCode.SWITCH_COOLDOWN,result.getCode());
        assertEquals(cooldown,result.getCooldownRemainingMillis());
        assertEquals(100_000L + cooldown,result.getNextSwitchAt());
        assertFalse(result.isSuccess());
    }
}
