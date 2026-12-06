package org.moboxmc.MoBoxGame.VIP.Util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * VIP 时长解析器。
 *
 * <p>支持 y、d、h、m、s 单字母单位，可组合，例如 1y30d、12h、30m。</p>
 */
public final class DurationParser {
    private static final long SECOND = 1000L;
    private static final long MINUTE = 60L * SECOND;
    private static final long HOUR = 60L * MINUTE;
    private static final long DAY = 24L * HOUR;
    private static final long YEAR = 365L * DAY;
    private static final Pattern TOKEN = Pattern.compile("(\\d+)([smhdwy])");

    private DurationParser() {
    }

    public static long parseMillis(String value) {
        if (value == null) {
            throw new IllegalArgumentException("时间不能为空");
        }
        String input = value.trim().toLowerCase();
        if (input.isEmpty()) {
            throw new IllegalArgumentException("时间不能为空");
        }
        Matcher matcher = TOKEN.matcher(input);
        int position = 0;
        long total = 0L;
        while (position < input.length()) {
            if (!matcher.find(position) || matcher.start() != position) {
                throw new IllegalArgumentException("无效时间格式：" + value);
            }
            long amount;
            try {
                amount = Long.parseLong(matcher.group(1));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("时间数值过大：" + value,e);
            }
            long unit = unitMillis(matcher.group(2).charAt(0));
            long part;
            try {
                part = Math.multiplyExact(amount,unit);
                total = Math.addExact(total,part);
            } catch (ArithmeticException e) {
                throw new IllegalArgumentException("时间超出可表示范围：" + value,e);
            }
            position = matcher.end();
        }
        if (total <= 0L) {
            throw new IllegalArgumentException("时间必须大于 0：" + value);
        }
        return total;
    }

    private static long unitMillis(char unit) {
        switch (unit) {
            case 's':
                return SECOND;
            case 'm':
                return MINUTE;
            case 'h':
                return HOUR;
            case 'd':
                return DAY;
            case 'w':
                return 7L * DAY;
            case 'y':
                return YEAR;
            default:
                throw new IllegalArgumentException("未知时间单位：" + unit);
        }
    }
}