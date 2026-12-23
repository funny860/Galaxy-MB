package com.medbilling.core.scan;

import java.time.YearMonth;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads GS1 element strings, with or without brackets around the identifiers. */
public final class Gs1Parser {
    private static final char GS = '\u001D';
    private static final Pattern BRACKETED = Pattern.compile("\\((\\d{2})\\)([^(]*)");
    private static final Pattern GTIN = Pattern.compile("\\d{14}");

    private Gs1Parser() {
    }

    public static Optional<Gs1Data> parse(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        return raw.contains("(01)") ? bracketed(raw) : plain(raw);
    }

    private static Optional<Gs1Data> bracketed(String raw) {
        String gtin = null;
        String batch = null;
        YearMonth expiry = null;
        Matcher m = BRACKETED.matcher(raw);
        while (m.find()) {
            String value = m.group(2).replace(String.valueOf(GS), "");
            switch (m.group(1)) {
                case "01" -> gtin = value;
                case "10" -> batch = value;
                case "17" -> expiry = expiry(value);
                default -> { }
            }
        }
        return gtin != null && GTIN.matcher(gtin).matches()
                ? Optional.of(new Gs1Data(gtin, batch, expiry))
                : Optional.empty();
    }

    private static Optional<Gs1Data> plain(String raw) {
        if (raw.length() < 16 || !raw.startsWith("01") || !GTIN.matcher(raw.substring(2, 16)).matches()) {
            return Optional.empty();
        }
        String gtin = raw.substring(2, 16);
        String batch = null;
        YearMonth expiry = null;
        int i = 16;
        while (i < raw.length()) {
            if (raw.charAt(i) == GS) {
                i++;
                continue;
            }
            if (i + 2 > raw.length()) {
                break;
            }
            String ai = raw.substring(i, i + 2);
            i += 2;
            switch (ai) {
                case "11", "17" -> {
                    if (i + 6 > raw.length()) {
                        return Optional.of(new Gs1Data(gtin, batch, expiry));
                    }
                    String date = raw.substring(i, i + 6);
                    if (ai.equals("17")) {
                        expiry = expiry(date);
                    }
                    i += 6;
                }
                case "10", "21" -> {
                    int end = raw.indexOf(GS, i);
                    if (end < 0) {
                        end = raw.length();
                    }
                    if (ai.equals("10")) {
                        batch = raw.substring(i, end);
                    }
                    i = end;
                }
                default -> i = raw.length();
            }
        }
        return Optional.of(new Gs1Data(gtin, batch, expiry));
    }

    private static YearMonth expiry(String yymmdd) {
        if (yymmdd.length() < 4 || !yymmdd.chars().allMatch(Character::isDigit)) {
            return null;
        }
        int month = Integer.parseInt(yymmdd.substring(2, 4));
        if (month < 1 || month > 12) {
            return null;
        }
        return YearMonth.of(2000 + Integer.parseInt(yymmdd.substring(0, 2)), month);
    }
}
