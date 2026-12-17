package com.medbilling.core.money;

import java.util.regex.Pattern;

/** Percentages as whole basis points (500 = 5%). */
public final class Percent {
    private static final Pattern NUMBER = Pattern.compile("\\d{1,3}(\\.\\d{1,2})?");

    private Percent() {
    }

    /** Reads a discount like {@code 10}, {@code 12.5%}; 0–100. */
    public static int parse(String input) {
        String s = input == null ? "" : input.replace("%", "").replace(" ", "").strip();
        if (!NUMBER.matcher(s).matches()) {
            throw new IllegalArgumentException("Type a discount like 10 or 12.5");
        }
        int bp = toBasisPoints(s);
        if (bp > 10_000) {
            throw new IllegalArgumentException("Discount must be between 0% and 100%");
        }
        return bp;
    }

    /** {@code 500} → {@code 5}, {@code 1250} → {@code 12.5}. */
    public static String format(int basisPoints) {
        int whole = basisPoints / 100;
        int fraction = Math.abs(basisPoints % 100);
        if (fraction == 0) {
            return Integer.toString(whole);
        }
        String digits = fraction < 10 ? "0" + fraction : Integer.toString(fraction);
        if (digits.endsWith("0")) {
            digits = digits.substring(0, 1);
        }
        return (basisPoints < 0 && whole == 0 ? "-" : "") + whole + "." + digits;
    }

    static int toBasisPoints(String number) {
        int dot = number.indexOf('.');
        int whole = Integer.parseInt(dot < 0 ? number : number.substring(0, dot));
        int fraction = 0;
        if (dot >= 0) {
            String f = number.substring(dot + 1);
            fraction = Integer.parseInt(f.length() == 1 ? f + "0" : f);
        }
        return whole * 100 + fraction;
    }
}
