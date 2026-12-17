package com.medbilling.core.billing;

import java.time.LocalDate;

/** Bill numbers like 26-27/000001: the Indian financial year (April to March), then a sequence. */
public final class BillNumbers {
    private BillNumbers() {
    }

    public static String financialYear(LocalDate date) {
        int start = date.getMonthValue() >= 4 ? date.getYear() : date.getYear() - 1;
        return String.format("%02d-%02d", start % 100, (start + 1) % 100);
    }

    public static String format(String financialYear, long sequence) {
        return String.format("%s/%06d", financialYear, sequence);
    }
}
