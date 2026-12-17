package com.medbilling.core;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

public final class TestData {
    public static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    public static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-17T08:30:00Z"), ZONE);
    public static final LocalDate TODAY = LocalDate.of(2026, 12, 17);

    private TestData() {
    }
}
