package org.moboxmc.MoBoxGame.VIP.Util;

import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * 日期与倍率展示工具。
 */
public final class TimeFormats {
    private TimeFormats() {
    }

    public static String formatDateTime(long millis, String pattern, ZoneId zoneId) {
        if (millis <= 0L) {
            return "-";
        }
        SimpleDateFormat format = new SimpleDateFormat(pattern,Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone(zoneId));
        return format.format(new Date(millis));
    }

    public static String formatMultiplier(double multiplier, String pattern) {
        DecimalFormat format = new DecimalFormat(pattern);
        return format.format(multiplier);
    }

    public static String claimDate(long now, ZoneId zoneId, int resetHour) {
        Instant instant = Instant.ofEpochMilli(now);
        ZonedDateTime zoned = instant.atZone(zoneId);
        LocalDate logicalDate = zoned.minusHours(resetHour).toLocalDate();
        return logicalDate.toString();
    }

    public static ZoneId parseZone(String value) {
        try {
            return ZoneId.of(value);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("时区无效：" + value,e);
        }
    }
}