package com.medbilling.core;

import com.medbilling.core.catalog.Product;
import com.medbilling.core.catalog.Schedule;
import com.medbilling.core.money.Money;
import com.medbilling.core.stock.Batch;
import com.medbilling.core.stock.BatchRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.UUID;

public final class TestData {
    public static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    public static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-17T08:30:00Z"), ZONE);
    public static final LocalDate TODAY = LocalDate.of(2026, 12, 17);

    public static final Product DOLO = new Product(id(1), "DOLO 650 TAB", "Paracetamol", "Micro Labs", "30049099",
            500, 10, "TAB", Schedule.NONE, 1000);
    public static final Product CEFIX = new Product(id(2), "CEFIX 200 TAB", "Cefixime", "Acme Pharma", "30042019",
            500, 10, "TAB", Schedule.H1, 0);
    public static final Product COFREX = new Product(id(3), "COFREX SYRUP 100ML", "Dextromethorphan", "Acme Pharma",
            "30049099", 1800, 1, "PCS", Schedule.NONE, 0);
    public static final Product METHYLPHEN = new Product(id(4), "METHYLPHEN 10 TAB", "Methylphenidate", "Acme Pharma",
            "30049099", 500, 10, "TAB", Schedule.X, 0);

    private TestData() {
    }

    public static Product product(String name, String generic) {
        return new Product(UUID.randomUUID(), name, generic, "Acme Pharma", "30049099", 500, 10, "TAB",
                Schedule.NONE, 0);
    }

    /** Inserts a batch with purchase rate zero; {@code yyyyMm} like {@code 2027-08}. */
    public static Batch batch(BatchRepository repo, Product p, String batchNo, String yyyyMm, long mrpPaise, int units) {
        return repo.insert(p.id(), batchNo, YearMonth.parse(yyyyMm), Money.ofPaise(mrpPaise), Money.ZERO, units);
    }

    /** A clock tests can move forward. */
    public static final class MutableClock extends Clock {
        private Instant now;
        private final ZoneId zone;

        public MutableClock(Clock start) {
            this(start.instant(), start.getZone());
        }

        private MutableClock(Instant now, ZoneId zone) {
            this.now = now;
            this.zone = zone;
        }

        public void advance(Duration by) {
            now = now.plus(by);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId newZone) {
            return new MutableClock(now, newZone);
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private static UUID id(int n) {
        return UUID.fromString(String.format("00000000-0000-0000-0000-%012d", n));
    }
}
