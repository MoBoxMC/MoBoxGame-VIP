package org.moboxmc.MoBoxGame.VIP.Service;

import org.junit.Test;
import org.moboxmc.MoBoxGame.VIP.API.VipGrant;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class VipGrantSelectionTest {
    private final UUID uuid = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Test
    public void selectsHighestLevelThenLatestExpiry() {
        VipGrant low = grant(1,5000L);
        VipGrant sameLevelEarlier = grant(2,2000L);
        VipGrant sameLevelLater = grant(2,4000L);
        VipGrant expiredHighest = grant(3,500L);
        List<VipGrant> grants = Arrays.asList(low,sameLevelEarlier,sameLevelLater,expiredHighest);

        List<VipGrant> active = VipGrantSelection.activeSorted(grants,1000L);
        assertEquals(3,active.size());
        assertEquals(2,active.get(0).getLevel());
        assertEquals(4000L,active.get(0).getExpiresAt());
        assertEquals(2,active.get(1).getLevel());
        assertEquals(2000L,active.get(1).getExpiresAt());
        assertEquals(1,active.get(2).getLevel());
        assertEquals(4000L,VipGrantSelection.current(grants,1000L).getExpiresAt());
    }

    @Test
    public void fallsBackToLowerLevelAfterHigherExpires() {
        VipGrant bronze = grant(1,5000L);
        VipGrant silver = grant(2,3000L);
        List<VipGrant> grants = Arrays.asList(bronze,silver);

        assertEquals(2,VipGrantSelection.current(grants,1000L).getLevel());
        assertEquals(1,VipGrantSelection.current(grants,3500L).getLevel());
        assertNull(VipGrantSelection.current(grants,6000L));
    }

    private VipGrant grant(int level, long expiresAt) {
        return new VipGrant(uuid,level,expiresAt,"test",1000L);
    }
}