package com.medbilling.core.billing;

import java.time.LocalDate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bill numbers like 26-27/000001: the Indian financial year (April to March), then a sequence. Counters other than
 * the first add their number, as in 26-27/C2-000001, so two counters never hand out the same number.
 */
public final class BillNumbers {
    private static final Pattern COUNTER = Pattern.compile("/C(\\d+)-");

    private BillNumbers() {
    }

    public static String financialYear(LocalDate date) {
        int start = date.getMonthValue() >= 4 ? date.getYear() : date.getYear() - 1;
        return String.format("%02d-%02d", start % 100, (start + 1) % 100);
    }

    public static String format(String financialYear, long sequence) {
        return format(financialYear, 1, sequence);
    }

    public static String format(String financialYear, int counter, long sequence) {
        return counter == 1 ? String.format("%s/%06d", financialYear, sequence)
                : String.format("%s/C%d-%06d", financialYear, counter, sequence);
    }

    /** The counter that issued the bill number. */
    public static int counterOf(String billNo) {
        Matcher m = COUNTER.matcher(billNo);
        return m.find() ? Integer.parseInt(m.group(1)) : 1;
    }

    /** The name of the sequence a counter numbers its bills from in a financial year. */
    static String sequenceName(String financialYear, int counter) {
        return counter == 1 ? "bill:" + financialYear : "bill:" + financialYear + ":C" + counter;
    }
}
