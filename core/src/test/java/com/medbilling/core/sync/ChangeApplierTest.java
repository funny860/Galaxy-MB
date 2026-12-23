package com.medbilling.core.sync;

import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.TODAY;
import static com.medbilling.core.sync.TestShop.DOLO_CSV;
import static com.medbilling.core.sync.TestShop.ship;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.medbilling.core.TestData.MutableClock;
import com.medbilling.core.billing.Bill;
import com.medbilling.core.billing.BillDraft;
import com.medbilling.core.billing.PaymentMode;
import com.medbilling.core.catalog.Product;
import com.medbilling.core.settings.ShopProfile;
import com.medbilling.core.staff.Staff;
import com.medbilling.core.staff.StaffRole;
import com.medbilling.core.stock.StockException;
import com.medbilling.core.stockin.InvoiceParser;
import java.io.StringReader;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ChangeApplierTest {
    private final TestShop main = new TestShop(1, CLOCK);
    private final TestShop c2 = new TestShop(2, CLOCK);

    @AfterEach
    void close() {
        main.close();
        c2.close();
    }

    @Test
    void stockInOnMainReachesTheCounter() {
        main.importInvoice("INV-1", DOLO_CSV);
        ship(main, c2);
        assertThat(c2.search.search("dolo", 5)).extracting(Product::name).containsExactly("DOLO 650 TAB");
        assertThat(c2.batches.findByShortCode("MB0000001").orElseThrow().unitsInStock()).isEqualTo(120);
        assertThat(c2.stockIn.preview("ABC Pharma", "INV-1", TODAY,
                InvoiceParser.parseCsv(new StringReader(DOLO_CSV)))
                .canImport()).isFalse();                       // the invoice arrived too, so it can't come in twice
    }

    @Test
    void billOnCounterTakesStockOnMain() {
        main.importInvoice("INV-1", DOLO_CSV);
        ship(main, c2);
        Bill bill = c2.sell(c2.dolo(), 20);
        assertThat(bill.billNo()).isEqualTo("26-27/C2-000001");
        ship(c2, main);
        assertThat(main.batches.findByShortCode("MB0000001").orElseThrow().unitsInStock()).isEqualTo(100);
        assertThat(main.bills.findByNumber("26-27/C2-000001")).contains(bill);
    }

    @Test
    void paymentModeAndWhoBilledTravelWithTheBill() {
        main.importInvoice("INV-1", DOLO_CSV);
        ship(main, c2);
        BillDraft draft = new BillDraft(c2.batches, CLOCK);
        draft.addProduct(c2.dolo(), 10);
        draft.setPaymentMode(PaymentMode.CARD);
        Bill bill = c2.bills.finalizeBill(draft, "Asha");
        ship(c2, main);
        assertThat(main.bills.findByNumber(bill.billNo()).orElseThrow())
                .extracting(Bill::paymentMode, Bill::billedBy).containsExactly(PaymentMode.CARD, "Asha");
    }

    @Test
    void staffAndTheirPinsReachEveryCounter() {
        MutableClock clock = new MutableClock(CLOCK);
        try (TestShop one = new TestShop(1, clock); TestShop two = new TestShop(2, clock)) {
            Staff asha = one.staff.add("Asha", "2580", StaffRole.OWNER);
            Staff ravi = one.staff.add("Ravi", "1111", StaffRole.STAFF);
            ship(one, two);
            assertThat(two.staff.all()).extracting(Staff::name).containsExactly("Asha", "Ravi");
            assertThat(two.staff.ownerExists()).isTrue();
            assertThat(two.staff.pinMatches(asha.id(), "2580")).isTrue();
            clock.advance(Duration.ofMinutes(1));
            two.staff.changePin(ravi.id(), "2222");               // changed on a counter, seen on the main one
            ship(two, one);
            assertThat(one.staff.pinMatches(ravi.id(), "2222")).isTrue();
            clock.advance(Duration.ofMinutes(1));
            one.staff.remove(ravi.id());
            ship(one, two);
            assertThat(two.staff.all()).extracting(Staff::name).containsExactly("Asha");
            clock.advance(Duration.ofMinutes(1));
            one.staff.removeAll();
            ship(one, two);
            assertThat(two.staff.ownerExists()).isFalse();
        }
    }

    @Test
    void aRoundOfChangesTellsTheCounterOnceWhatKindsArrived() {   // so a counter sees staff changed elsewhere
        List<Set<String>> told = new ArrayList<>();
        c2.applier.onApplied(told::add);
        main.importInvoice("INV-1", DOLO_CSV);
        main.staff.add("Asha", "2580", StaffRole.OWNER);
        main.staff.add("Ravi", "1111", StaffRole.STAFF);
        assertThat(c2.applier.applyAll(main.log.after(0, 0, 100))).isEqualTo(main.log.after(0, 0, 100).size());
        assertThat(told).hasSize(1);
        assertThat(told.get(0)).contains("purchase", "staff");
        assertThat(c2.applier.applyAll(main.log.after(0, 0, 100))).isZero();      // nothing new: nobody is told
        assertThat(told).hasSize(1);
        Staff mohan = main.staff.add("Mohan", "4321", StaffRole.STAFF);
        Change added = main.log.after(0, 0, 100).stream().filter(c -> c.entity().equals(mohan.id().toString()))
                .findFirst().orElseThrow();
        assertThat(c2.applier.apply(added)).isTrue();                              // one change on its own too
        assertThat(told).containsExactly(told.get(0), Set.of("staff"));
    }

    @Test
    void whatWasAppliedIsToldEvenWhenALaterChangeFails() {   // the staff change is in; the round is pulled again
        List<Set<String>> told = new ArrayList<>();
        c2.applier.onApplied(told::add);
        main.staff.add("Asha", "2580", StaffRole.OWNER);
        Change asha = main.log.after(0, 0, 100).get(0);
        Change unknown = new Change(0, java.util.UUID.randomUUID(), 1, "no-such-kind", "x", "{}", asha.createdAt());
        assertThatThrownBy(() -> c2.applier.applyAll(List.of(asha, unknown)))
                .hasMessage("Unknown change kind no-such-kind");
        assertThat(told).containsExactly(Set.of("staff"));
    }

    @Test
    void applyingTwiceChangesNothing() {
        main.importInvoice("INV-1", DOLO_CSV);
        ship(main, c2);
        Change purchase = main.log.after(0, 0, 100).stream().filter(c -> c.kind().equals("purchase"))
                .findFirst().orElseThrow();
        assertThat(c2.applier.apply(purchase)).isFalse();
        ship(main, c2);
        assertThat(c2.batches.findByShortCode("MB0000001").orElseThrow().unitsInStock()).isEqualTo(120);
    }

    @Test
    void lastStripSoldOnTwoCountersKeepsBothBills() {   // Review Focus 2
        main.importInvoice("INV-1", "Item Name,Pack,Batch No,Exp,Qty,MRP,GST %\nDOLO 650 TAB,1x10,DL1,08/27,1,30.20,5\n");
        ship(main, c2);
        main.sell(main.dolo(), 10);                            // cut off from each other,
        c2.sell(c2.dolo(), 10);                                // both sell the one strip
        ship(main, c2);
        ship(c2, main);
        for (TestShop s : List.of(main, c2)) {
            assertThat(s.bills.billsOn(TODAY)).extracting(Bill::billNo)
                    .containsExactly("26-27/000001", "26-27/C2-000001");
            assertThat(s.batches.findByShortCode("MB0000001").orElseThrow().unitsInStock()).isEqualTo(-10);
            assertThat(s.batches.sellableUnits(s.dolo().id(), TODAY)).isZero();
        }
        assertThatThrownBy(() -> c2.sell(c2.dolo(), 10)).isInstanceOf(StockException.class);
    }

    @Test
    void cancellingOnTwoCountersRestoresStockOnce() {
        main.importInvoice("INV-1", DOLO_CSV);
        Bill bill = main.sell(main.dolo(), 20);
        ship(main, c2);
        main.bills.cancel(bill.billNo());
        c2.bills.cancel(bill.billNo());
        ship(main, c2);
        ship(c2, main);
        for (TestShop s : List.of(main, c2)) {
            assertThat(s.batches.findByShortCode("MB0000001").orElseThrow().unitsInStock()).isEqualTo(120);
            assertThat(s.bills.findByNumber(bill.billNo()).orElseThrow().cancelled()).isTrue();
        }
    }

    @Test
    void laterChangeWinsOnBothCounters() {
        MutableClock clock = new MutableClock(CLOCK);
        try (TestShop a = new TestShop(1, clock); TestShop b = new TestShop(2, clock)) {
            a.customers.remember("9848012345", "Ravi");
            clock.advance(Duration.ofMinutes(1));
            b.customers.remember("9848012345", "Ravi Kumar");
            ship(b, a);                                            // the newer name reaches a first,
            ship(a, b);                                            // then a's older one reaches b
            assertThat(a.customers.nameFor("9848012345")).contains("Ravi Kumar");
            assertThat(b.customers.nameFor("9848012345")).contains("Ravi Kumar");
        }
    }

    @Test
    void laterBarcodeLinkWinsOnBothCounters() {
        MutableClock clock = new MutableClock(CLOCK);
        try (TestShop a = new TestShop(1, clock); TestShop b = new TestShop(2, clock)) {
            a.importInvoice("INV-1", DOLO_CSV + "CEFIX 200 TAB,10'S,CF1,03/2027,3,109.00,5\n");
            ship(a, b);
            Product cefix = a.products.findAll().stream().filter(p -> p.name().startsWith("CEFIX")).findFirst()
                    .orElseThrow();
            b.barcodes.link("8901234567890", cefix.id());
            clock.advance(Duration.ofMinutes(1));
            a.barcodes.link("8901234567890", a.dolo().id());
            ship(a, b);
            ship(b, a);
            assertThat(a.barcodes.findProductId("8901234567890")).contains(a.dolo().id());
            assertThat(b.barcodes.findProductId("8901234567890")).contains(a.dolo().id());
        }
    }

    @Test
    void sharedSettingsArriveButPrintersStayLocal() {
        c2.settings.save(new ShopProfile("My Medical Store", "", "", "", "", "EPSON TM-T82", 48, ""));
        main.settings.save(new ShopProfile("SAI MEDICALS", "12 MG Road", "", "", "", "TVS RP3160", 32, "TSC TE244"));
        main.settings.setDraftExpiryMinutes(30);
        ship(main, c2);
        assertThat(c2.settings.load()).isEqualTo(
                new ShopProfile("SAI MEDICALS", "12 MG Road", "", "", "", "EPSON TM-T82", 48, ""));
        assertThat(c2.settings.draftExpiryMinutes()).isEqualTo(30);
    }

    @Test
    void appliedChangesKeepTheirCounterAndAreNotLoggedAgain() {
        main.importInvoice("INV-1", DOLO_CSV);
        ship(main, c2);
        assertThat(c2.log.after(0, 0, 100)).extracting(Change::id)
                .containsExactlyElementsOf(main.log.after(0, 0, 100).stream().map(Change::id).toList());
        assertThat(c2.log.after(0, 0, 100)).extracting(Change::counter).containsOnly(1);
        assertThat(c2.log.madeBy(2, 0, 100)).isEmpty();
    }
}
