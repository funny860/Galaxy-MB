package com.medbilling.desktop;

import com.medbilling.core.catalog.Schedule;

/** How stock and schedules read on screen (printed bills keep Quantity's 2x10). */
final class StockText {
    private StockText() {
    }

    /** {@code 13 packs}, {@code 13 packs 5 TAB}, {@code 5 TAB}; items sold by the piece: {@code 5 PCS}. */
    static String packs(int units, int packSize, String unit) {
        if (packSize <= 1) {
            return units + " " + unit;
        }
        String sign = units < 0 ? "-" : "";
        int all = Math.abs(units);
        int packs = all / packSize;
        int loose = all % packSize;
        if (packs == 0 && loose > 0) {
            return sign + loose + " " + unit;
        }
        String text = sign + packs + (packs == 1 ? " pack" : " packs");
        return loose == 0 ? text : text + " " + loose + " " + unit;
    }

    /** No schedule reads {@code None}, on Items and Stock in alike. */
    static String schedule(Schedule s) {
        return s == null ? "" : s == Schedule.NONE ? "None" : s.name();
    }
}
