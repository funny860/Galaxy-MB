package com.medbilling.core.stock;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Quantities are kept in loose units; packs are typed as a bare number, loose units with a t. */
public final class Quantity {
    private static final Pattern INPUT = Pattern.compile("(\\d{1,4})\\s*(t?)", Pattern.CASE_INSENSITIVE);

    private Quantity() {
    }

    /** {@code 2} with pack size 10 → 20 units; {@code 15t} → 15 units. */
    public static int parseUnits(String input, int packSize) {
        Matcher m = INPUT.matcher(input == null ? "" : input.strip());
        if (!m.matches()) {
            throw new IllegalArgumentException("Type packs (2) or loose units (15t)");
        }
        int n = Integer.parseInt(m.group(1));
        if (n == 0) {
            throw new IllegalArgumentException("Quantity must be more than 0");
        }
        return m.group(2).isEmpty() ? n * packSize : n;
    }

    /** {@code 2x10} when the units make whole packs, else {@code 15 TAB}. */
    public static String display(int units, int packSize, String unit) {
        if (packSize > 1 && units % packSize == 0) {
            return (units / packSize) + "x" + packSize;
        }
        return units + " " + unit;
    }
}
