package com.medbilling.core.sync;

import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.sync.TestShop.DOLO_CSV;
import static com.medbilling.core.sync.TestShop.ship;
import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.TestData.MutableClock;
import com.medbilling.core.catalog.Product;
import com.medbilling.core.catalog.Schedule;
import com.medbilling.core.staff.Session;
import com.medbilling.core.staff.Staff;
import com.medbilling.core.staff.StaffRole;
import com.medbilling.core.stock.CorrectionReason;
import com.medbilling.core.stock.StockCorrection;
import com.medbilling.core.stock.StockCorrectionService;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Item edits, unlinked barcodes and stock corrections reach every counter. */
class ItemChangesSyncTest {
    private static final String CODE = "8901234567890";

    private final MutableClock clock = new MutableClock(CLOCK);
    private final TestShop main = new TestShop(1, clock);
    private final TestShop c2 = new TestShop(2, clock);

    @AfterEach
    void close() {
        main.close();
        c2.close();
    }

    private UUID dl1(TestShop shop) {
        return shop.batches.findByShortCode("MB0000001").orElseThrow().id();
    }

    private int stock(TestShop shop) {
        return shop.batches.findById(dl1(shop)).orElseThrow().unitsInStock();
    }

    @Test
    void stockCorrectionsMadeOnTwoCountersBothCount() {
        main.importInvoice("INV-1", DOLO_CSV);                       // 120 units
        ship(main, c2);
        new StockCorrectionService(main.db, clock).takeOff(dl1(main), 20, CorrectionReason.DAMAGED, "");
        new StockCorrectionService(c2.db, clock).setCount(dl1(c2), 110, CorrectionReason.COUNT_CORRECTION, "");
        ship(main, c2);
        ship(c2, main);
        for (TestShop s : List.of(main, c2)) {
            assertThat(stock(s)).isEqualTo(90);
            assertThat(new StockCorrectionService(s.db, clock).history(dl1(s)))
                    .extracting(StockCorrection::reason)
                    .containsExactlyInAnyOrder(CorrectionReason.DAMAGED, CorrectionReason.COUNT_CORRECTION);
        }
    }

    @Test
    void counterTwoShowsWhoMadeACorrection() {
        main.importInvoice("INV-1", DOLO_CSV);
        ship(main, c2);
        Session session = new Session(main.staff);
        session.add("Asha", "2580", StaffRole.OWNER);
        Staff ravi = session.add("Ravi", "1111", StaffRole.STAFF);
        session.signIn(ravi.id(), "1111");
        new StockCorrectionService(main.db, clock, session).takeOff(dl1(main), 20, CorrectionReason.DAMAGED, "");
        ship(main, c2);
        assertThat(new StockCorrectionService(c2.db, clock).history(dl1(c2)))
                .extracting(StockCorrection::madeBy).containsExactly("Ravi");
    }

    @Test
    void aCorrectionFromAnOlderCounterWithoutAPersonStillApplies() {
        main.importInvoice("INV-1", DOLO_CSV);
        ship(main, c2);
        String id = UUID.randomUUID().toString();
        main.db.inTransaction(c -> {
            com.medbilling.core.sync.ChangeLog.record(c, java.time.LocalDateTime.of(2026, 12, 17, 14, 0),
                    "stock-correction", id, com.google.gson.JsonParser.parseString("{\"id\":\"" + id
                            + "\",\"batchId\":\"" + dl1(main) + "\",\"unitsBefore\":120,\"delta\":-20,"
                            + "\"reason\":\"DAMAGED\",\"note\":\"\",\"createdAt\":\"2026-12-17T14:00:00\"}"));
            return null;
        });
        ship(main, c2);
        assertThat(stock(c2)).isEqualTo(100);
        assertThat(new StockCorrectionService(c2.db, clock).history(dl1(c2)))
                .extracting(StockCorrection::madeBy).containsExactly("");
    }

    @Test
    void aCorrectionArrivingTwiceCountsOnce() {
        main.importInvoice("INV-1", DOLO_CSV);
        ship(main, c2);
        new StockCorrectionService(main.db, clock).takeOff(dl1(main), 20, CorrectionReason.EXPIRED, "Exp 08/27");
        ship(main, c2);
        ship(main, c2);
        assertThat(stock(c2)).isEqualTo(100);
        assertThat(new StockCorrectionService(c2.db, clock).history(dl1(c2)))
                .extracting(StockCorrection::note).containsExactly("Exp 08/27");
    }

    @Test
    void anItemEditedOnOneCounterChangesOnEvery() {
        main.importInvoice("INV-1", DOLO_CSV);
        ship(main, c2);
        Product dolo = main.dolo();
        main.products.edit(new Product(dolo.id(), dolo.name(), "Paracetamol", "Micro Labs", "30049099", 1200,
                dolo.packSize(), dolo.unit(), Schedule.H, 1000));
        ship(main, c2);
        Product there = c2.dolo();
        assertThat(there.genericName()).isEqualTo("Paracetamol");
        assertThat(there.manufacturer()).isEqualTo("Micro Labs");
        assertThat(there.gstBasisPoints()).isEqualTo(1200);
        assertThat(there.schedule()).isEqualTo(Schedule.H);
        assertThat(there.defaultDiscountBasisPoints()).isEqualTo(1000);
        assertThat(c2.search.search("paracetamol", 5)).extracting(Product::name).containsExactly("DOLO 650 TAB");
    }

    @Test
    void anUnlinkedBarcodeIsUnknownOnEveryCounter() {
        main.importInvoice("INV-1", DOLO_CSV);
        main.barcodes.link(CODE, main.dolo().id());
        ship(main, c2);
        assertThat(c2.barcodes.findProductId(CODE)).isPresent();
        clock.advance(Duration.ofMinutes(1));
        c2.barcodes.unlink(CODE);
        ship(c2, main);
        ship(main, c2);
        assertThat(main.barcodes.findProductId(CODE)).isEmpty();
        assertThat(c2.barcodes.findProductId(CODE)).isEmpty();
    }

    @Test
    void aLinkMadeAfterTheUnlinkStaysEvenIfTheUnlinkArrivesLate() {
        main.importInvoice("INV-1", DOLO_CSV);
        main.barcodes.link(CODE, main.dolo().id());
        ship(main, c2);
        clock.advance(Duration.ofMinutes(1));
        main.barcodes.unlink(CODE);                                  // main unlinks,
        clock.advance(Duration.ofMinutes(1));
        c2.barcodes.link(CODE, c2.dolo().id());                      // then c2 links it again before hearing
        ship(c2, main);
        ship(main, c2);
        assertThat(main.barcodes.findProductId(CODE)).contains(main.dolo().id());
        assertThat(c2.barcodes.findProductId(CODE)).contains(main.dolo().id());
    }

    @Test
    void anOlderLinkArrivingAfterTheUnlinkDoesNotBringTheCodeBack() {
        main.importInvoice("INV-1", DOLO_CSV);
        main.barcodes.link(CODE, main.dolo().id());
        ship(main, c2);
        clock.advance(Duration.ofMinutes(1));
        c2.barcodes.link(CODE, c2.dolo().id());                      // c2 links it again, not yet shipped
        clock.advance(Duration.ofMinutes(1));
        main.barcodes.unlink(CODE);                                  // main unlinks it later
        try (TestShop c3 = new TestShop(3, clock)) {
            ship(main, c3);                                          // c3 hears the unlink first,
            ship(c2, c3);                                            // then c2's older link
            assertThat(c3.barcodes.findProductId(CODE)).isEmpty();
        }
    }
}
