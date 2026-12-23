package com.medbilling.core.money;

import java.util.regex.Pattern;

/** An amount of money in whole paise. */
public record Money(long paise) implements Comparable<Money> {
    public static final Money ZERO = new Money(0);
    private static final Pattern RUPEES = Pattern.compile("-?\\d+(\\.\\d{1,2})?");

    public static Money ofPaise(long paise) {
        return new Money(paise);
    }

    /** Reads an amount like {@code 1,234.50}, {@code ₹ 60} or {@code Rs. 7}. */
    public static Money parseRupees(String input) {
        String s = input == null ? "" : input.strip()
                .replace("₹", "")
                .replaceFirst("(?i)^rs\\.?", "")
                .replace(",", "")
                .replace(" ", "");
        if (!RUPEES.matcher(s).matches()) {
            throw new IllegalArgumentException("amount '" + input + "' not understood");
        }
        boolean negative = s.startsWith("-");
        if (negative) {
            s = s.substring(1);
        }
        int dot = s.indexOf('.');
        long rupees = Long.parseLong(dot < 0 ? s : s.substring(0, dot));
        long paise = 0;
        if (dot >= 0) {
            String fraction = s.substring(dot + 1);
            paise = Long.parseLong(fraction.length() == 1 ? fraction + "0" : fraction);
        }
        long total = rupees * 100 + paise;
        return new Money(negative ? -total : total);
    }

    public Money plus(Money other) {
        return new Money(paise + other.paise);
    }

    public Money minus(Money other) {
        return new Money(paise - other.paise);
    }

    public Money negate() {
        return new Money(-paise);
    }

    public boolean isZero() {
        return paise == 0;
    }

    /** {@code 60.40}, {@code -0.46}. */
    public String toPlainString() {
        long abs = Math.abs(paise);
        return (paise < 0 ? "-" : "") + (abs / 100) + "." + twoDigits(abs % 100);
    }

    /** Indian digit grouping: {@code 1,23,456.50}. */
    public String toIndianString() {
        long abs = Math.abs(paise);
        String rupees = Long.toString(abs / 100);
        StringBuilder grouped = new StringBuilder();
        if (rupees.length() <= 3) {
            grouped.append(rupees);
        } else {
            String head = rupees.substring(0, rupees.length() - 3);
            String tail = rupees.substring(rupees.length() - 3);
            int first = head.length() % 2;
            if (first > 0) {
                grouped.append(head, 0, first);
            }
            for (int i = first; i < head.length(); i += 2) {
                if (grouped.length() > 0) {
                    grouped.append(',');
                }
                grouped.append(head, i, i + 2);
            }
            grouped.append(',').append(tail);
        }
        return (paise < 0 ? "-" : "") + grouped + "." + twoDigits(abs % 100);
    }

    /** {@code numerator / denominator} rounded half up; numerator ≥ 0, denominator > 0. */
    public static long divideHalfUp(long numerator, long denominator) {
        if (numerator < 0 || denominator <= 0) {
            throw new IllegalArgumentException("divideHalfUp needs numerator >= 0 and denominator > 0");
        }
        return numerator / denominator + ((numerator % denominator) * 2 >= denominator ? 1 : 0);
    }

    @Override
    public int compareTo(Money other) {
        return Long.compare(paise, other.paise);
    }

    private static String twoDigits(long value) {
        return value < 10 ? "0" + value : Long.toString(value);
    }
}
