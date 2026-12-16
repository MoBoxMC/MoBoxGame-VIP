package org.moboxmc.MoBoxGame.VIP.Domain;

import org.junit.Test;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VipLegacyMigrationTest {
    private static final long DAY = 24L * 60L * 60L * 1000L;
    private final UUID uuid = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    public void aggregatesSameLevelAndClampsExpiredRows() {
        long now = 1000L;
        VipLegacyMigration.PlayerLegacyData data = new VipLegacyMigration.PlayerLegacyData();
        data.addGrant(1,now + 2L * DAY,"player");
        data.addGrant(1,now + 3L * DAY,"player");
        data.addGrant(3,now + 7L * DAY,"player");
        data.addGrant(4,now - 1L,"player");
        data.addGrant(5,now + DAY,"player");
        Map<UUID,VipLegacyMigration.PlayerLegacyData> source =
                java.util.Collections.singletonMap(uuid,data);

        Map<UUID,VipAccountState> plan = VipLegacyMigration.plan(
                java.util.Collections.<UUID>emptySet(),source,now);

        VipAccountState state = plan.get(uuid);
        assertEquals(5L * DAY,state.getRemaining(1));
        assertEquals(7L * DAY,state.getRemaining(3));
        assertEquals(0L,state.getRemaining(4));
        assertEquals(DAY,state.getRemaining(5));
        assertEquals(5,state.getActiveLevel());
        assertEquals(now,state.getLastAccountedAt());
    }

    @Test
    public void existingAccountBlocksRepeatedImport() {
        long now = 1000L;
        VipLegacyMigration.PlayerLegacyData data = new VipLegacyMigration.PlayerLegacyData();
        data.addGrant(2,now + 4L * DAY,"player");
        Map<UUID,VipLegacyMigration.PlayerLegacyData> source =
                java.util.Collections.singletonMap(uuid,data);

        Map<UUID,VipAccountState> first = VipLegacyMigration.plan(
                java.util.Collections.<UUID>emptySet(),source,now);
        assertTrue(first.containsKey(uuid));

        Set<UUID> existingAccounts = new HashSet<UUID>(first.keySet());
        Map<UUID,VipAccountState> second = VipLegacyMigration.plan(existingAccounts,source,now);
        assertFalse(second.containsKey(uuid));
        assertTrue(second.isEmpty());
    }
}
