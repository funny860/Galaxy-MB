package com.medbilling.core.stock;

import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Expiry months as written on packs and invoices. */
public final class Expiry {
    private static final Pattern MONTH_YEAR = Pattern.compile("(\\d{1,2})[/-](\\d{2}|\\d{4})");
    private static final Pattern NAME_YEAR = Pattern.compile("([A-Z]{3,9})\\.?\\s*[-/ ']?\\s*(\\d{2}|\\d{4})");
    private static final Pattern YEAR_MONTH = Pattern.compile("(\\d{4})-(\\d{1,2})");
    private static final Pattern DAY_MONTH_YEAR = Pattern.compile("(\\d{1,2})[/-](\\d{1,2})[/-](\\d{2}|\\d{4})");

    private Expiry() {
    }

    /**
     * Reads {@code 08/27}, {@code 8/27}, {@code 08-2027}, {@code AUG-27}, {@code Aug 2027}, {@code AUGUST 2027},
     * {@code Aug'27}, {@code SEPT-27}, {@code 2027-08}, {@code 31/08/2027}, {@code 31/08/27}.
     */
    public static YearMonth parse(String input) {
        String s = input == null ? "" : input.strip().toUpperCase(Locale.ROOT);
        Matcher m;
        Integer month = null;
        Integer year = null;
        if ((m = MONTH_YEAR.matcher(s)).matches()) {
            month = Integer.parseInt(m.group(1));
            year = year(m.group(2));
        } else if ((m = NAME_YEAR.matcher(s)).matches()) {
            month = monthNamed(m.group(1));
            year = year(m.group(2));
        } else if ((m = YEAR_MONTH.matcher(s)).matches()) {
            year = Integer.parseInt(m.group(1));
            month = Integer.parseInt(m.group(2));
        } else if ((m = DAY_MONTH_YEAR.matcher(s)).matches()) {
            int day = Integer.parseInt(m.group(1));
            month = day >= 1 && day <= 31 ? Integer.parseInt(m.group(2)) : null;
            year = year(m.group(3));
        }
        if (month == null || month < 1 || month > 12) {
            throw new IllegalArgumentException("expiry '" + input + "' not understood");
        }
        return YearMonth.of(year, month);
    }

    /** {@code 08/27}. */
    public static String format(YearMonth expiry) {
        int month = expiry.getMonthValue();
        int year = expiry.getYear() % 100;
        return (month < 10 ? "0" : "") + month + "/" + (year < 10 ? "0" : "") + year;
    }

    /** A batch marked 08/27 can be sold until 31 Aug 2027. */
    public static boolean isExpired(YearMonth expiry, LocalDate today) {
        return expiry.isBefore(YearMonth.from(today));
    }

    /** JAN, JUNE, SEPT and SEPTEMBER: a month's name or its first three or more letters. */
    private static Integer monthNamed(String word) {
        for (Month month : Month.values()) {
            if (month.name().startsWith(word)) {
                return month.getValue();
            }
        }
        return null;
    }

    private static int year(String digits) {
        int y = Integer.parseInt(digits);
        return digits.length() == 2 ? 2000 + y : y;
    }
}
