package org.moboxmc.MoBoxGame.VIP.Util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class DurationParserTest {
    @Test
    public void parsesSingleUnits() {
        assertEquals(1000L,DurationParser.parseMillis("1s"));
        assertEquals(60L * 1000L,DurationParser.parseMillis("1m"));
        assertEquals(60L * 60L * 1000L,DurationParser.parseMillis("1h"));
        assertEquals(24L * 60L * 60L * 1000L,DurationParser.parseMillis("1d"));
        assertEquals(7L * 24L * 60L * 60L * 1000L,DurationParser.parseMillis("1w"));
        assertEquals(365L * 24L * 60L * 60L * 1000L,DurationParser.parseMillis("1y"));
    }

    @Test
    public void parsesCombinedUnits() {
        assertEquals(31L * 24L * 60L * 60L * 1000L,DurationParser.parseMillis("30d24h"));
    }

    @Test
    public void rejectsInvalidInput() {
        assertInvalid("");
        assertInvalid("30");
        assertInvalid("1x");
        assertInvalid("1d-2h");
        assertInvalid("0d");
    }

    private void assertInvalid(String value) {
        try {
            DurationParser.parseMillis(value);
            fail("应拒绝无效时间：" + value);
        } catch (IllegalArgumentException expected) {
            //预期异常
        }
    }
}