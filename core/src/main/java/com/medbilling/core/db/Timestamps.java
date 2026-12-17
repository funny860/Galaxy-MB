package com.medbilling.core.db;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

/** Date-times are stored as ISO text to the second: {@code 2026-12-17T14:00:00}. */
public final class Timestamps {
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private Timestamps() {
    }

    public static LocalDateTime now(Clock clock) {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    }

    public static String format(LocalDateTime time) {
        return FORMAT.format(time);
    }

    public static LocalDateTime parse(String text) {
        return text == null ? null : LocalDateTime.parse(text);
    }
}
