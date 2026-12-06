package org.moboxmc.MoBoxGame.VIP.Util;

import org.junit.Test;

import java.time.ZoneId;

import static org.junit.Assert.assertEquals;

public class TimeFormatsTest {
    @Test
    public void appliesDailyResetHourToClaimDate() {
        ZoneId zone = ZoneId.of("Asia/Shanghai");
        long beforeReset = 1796497200000L; // 2026-12-06 03:00:00 +08:00
        long afterReset = 1796500800000L;  // 2026-12-06 04:00:00 +08:00
        assertEquals("2026-12-05",TimeFormats.claimDate(beforeReset,zone,4));
        assertEquals("2026-12-06",TimeFormats.claimDate(afterReset,zone,4));
    }

    @Test
    public void formatsMultiplier() {
        assertEquals("1.25",TimeFormats.formatMultiplier(1.25D,"0.##"));
    }
}