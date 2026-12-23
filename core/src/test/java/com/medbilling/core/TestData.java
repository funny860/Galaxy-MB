package com.medbilling.core;

import com.medbilling.core.catalog.BarcodeRepository;
import com.medbilling.core.catalog.Product;
import com.medbilling.core.catalog.ProductRepository;
import com.medbilling.core.catalog.Schedule;
import com.medbilling.core.db.Database;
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

    /**
     * An in-memory shop: DOLO, CEFIX, COFREX and METHYLPHEN with batches DL1 (MB0000001, 140), CF1 (MB0000002, 50),
     * SY1 (MB0000003, 5) and MP1 (MB0000004, 30); EAN 8901234567890 is DOLO.
     */
    public static Database seededDb() {
        Database db = Database.inMemory();
        ProductRepository products = new ProductRepository(db, CLOCK);
        for (Product p : new Product[] {DOLO, CEFIX, COFREX, METHYLPHEN}) {
            products.save(p);
        }
        BatchRepository batches = new BatchRepository(db, CLOCK);
        batch(batches, DOLO, "DL1", "2027-08", 3020, 140);
        batch(batches, CEFIX, "CF1", "2027-03", 10900, 50);
        batch(batches, COFREX, "SY1", "2027-08", 11500, 5);
        batch(batches, METHYLPHEN, "MP1", "2027-05", 5000, 30);
        new BarcodeRepository(db, CLOCK).link("8901234567890", DOLO.id());
        return db;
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
