package com.medbilling.core.billing;

import static com.medbilling.core.TestData.CEFIX;
import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.DOLO;
import static com.medbilling.core.TestData.TODAY;
import static com.medbilling.core.TestData.batch;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.medbilling.core.catalog.ProductRepository;
import com.medbilling.core.customer.CustomerRepository;
import com.medbilling.core.db.Database;
import com.medbilling.core.money.Money;
import com.medbilling.core.stock.Batch;
import com.medbilling.core.stock.BatchRepository;
import com.medbilling.core.stock.StockException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class BillServiceTest {
    private final Database db = Database.inMemory();
    private final ProductRepository products = new ProductRepository(db, CLOCK);
    private final BatchRepository batches = new BatchRepository(db, CLOCK);
    private final CustomerRepository customers = new CustomerRepository(db, CLOCK);
    private final BillService bills = new BillService(db, batches, customers, CLOCK);
    private final Batch b1;

    BillServiceTest() {
        products.save(DOLO);
        b1 = batch(batches, DOLO, "B1", "2027-08", 3020, 30);
    }

    @AfterEach
    void close() {
        db.close();
    }

    private BillDraft draft() {
        return new BillDraft(batches, CLOCK);
    }

    @Test
    void savesBillDecrementsStockRemembersCustomerAndNumbersFromOne() {
        BillDraft d = draft();
        d.setCustomer("9848012345", "Ravi Kumar");
        d.addProduct(DOLO, 20);
        Bill bill = bills.finalizeBill(d);
        assertThat(bill.billNo()).isEqualTo("26-27/000001");
        assertThat(bill.createdAt()).isEqualTo(LocalDateTime.of(2026, 12, 17, 14, 0));
        assertThat(bill.totals().payable()).isEqualTo(Money.ofPaise(5400));
        assertThat(batches.findById(b1.id()).orElseThrow().unitsInStock()).isEqualTo(10);
        assertThat(customers.nameFor("9848012345")).contains("Ravi Kumar");
        assertThat(bills.findByNumber("26-27/000001").orElseThrow().lines()).isEqualTo(bill.lines());
        BillDraft d2 = draft();
        d2.addProduct(DOLO, 10);
        assertThat(bills.finalizeBill(d2).billNo()).isEqualTo("26-27/000002");
    }

    @Test
    void savedBillReadsBackWhole() {
        BillDraft d = draft();
        d.setCustomer("9848012345", "Ravi Kumar");
        d.addProduct(DOLO, 20);
        d.setLineDiscount(0, 500);
        Bill bill = bills.finalizeBill(d);
        assertThat(bills.findByNumber(bill.billNo())).contains(bill);
    }

    @Test
    void paymentModeAndWhoBilledAreSavedWithTheBill() {
        BillDraft d = draft();
        d.addProduct(DOLO, 10);
        assertThat(d.paymentMode()).isEqualTo(PaymentMode.CASH);
        d.setPaymentMode(PaymentMode.UPI);
        Bill bill = bills.finalizeBill(d, "Asha");
        assertThat(bill.paymentMode()).isEqualTo(PaymentMode.UPI);
        assertThat(bill.billedBy()).isEqualTo("Asha");
        assertThat(bills.findByNumber(bill.billNo())).contains(bill);
    }

    @Test
    void billSavedWithoutChoosingIsCashAndNamesNobody() {
        BillDraft d = draft();
        d.addProduct(DOLO, 10);
        Bill bill = bills.finalizeBill(d);
        assertThat(bills.findByNumber(bill.billNo()).orElseThrow())
                .extracting(Bill::paymentMode, Bill::billedBy).containsExactly(PaymentMode.CASH, "");
    }

    @Test
    void emptyBillIsRefused() {
        assertThatThrownBy(() -> bills.finalizeBill(draft())).hasMessage("Bill is empty");
    }

    @Test
    void registerDrugWithoutDetailsIsRefused() {
        products.save(CEFIX);
        batch(batches, CEFIX, "CF1", "2027-03", 10900, 50);
        BillDraft d = draft();
        d.addProduct(CEFIX, 10);
        assertThatThrownBy(() -> bills.finalizeBill(d)).hasMessage("Missing: patient name, doctor name, doctor address");
    }

    @Test
    void stockTakenAwayBeforeSavingRejectsWholeBill() { // Review Focus 3
        BillDraft d = draft();
        d.addProduct(DOLO, 20);
        batches.removeUnits(b1.id(), 15);
        assertThatThrownBy(() -> bills.finalizeBill(d)).isInstanceOf(StockException.class)
                .hasMessage("Only 15 units of DOLO 650 TAB batch B1 left");
        assertThat(bills.billsOn(TODAY)).isEmpty();
        BillDraft d2 = draft();
        d2.addProduct(DOLO, 10);
        assertThat(bills.finalizeBill(d2).billNo()).isEqualTo("26-27/000001");
    }

    @Test
    void numberingRestartsInNewFinancialYear() { // Review Focus 5
        Clock march31 = Clock.fixed(Instant.parse("2027-03-31T18:00:00Z"), ZoneId.of("Asia/Kolkata")); // 23:30
        Clock april1 = Clock.fixed(Instant.parse("2027-03-31T18:40:00Z"), ZoneId.of("Asia/Kolkata")); // 00:10
        BillDraft d1 = new BillDraft(batches, march31);
        d1.addProduct(DOLO, 10);
        BillDraft d2 = new BillDraft(batches, april1);
        d2.addProduct(DOLO, 10);
        assertThat(new BillService(db, batches, customers, march31).finalizeBill(d1).billNo())
                .isEqualTo("26-27/000001");
        assertThat(new BillService(db, batches, customers, april1).finalizeBill(d2).billNo())
                .isEqualTo("27-28/000001");
    }

    @Test
    void cancelRestoresStockAndKeepsNumber() {
        BillDraft d = draft();
        d.addProduct(DOLO, 20);
        bills.finalizeBill(d);
        bills.cancel("26-27/000001");
        assertThat(batches.findById(b1.id()).orElseThrow().unitsInStock()).isEqualTo(30);
        assertThat(bills.findByNumber("26-27/000001").orElseThrow().cancelled()).isTrue();
        assertThatThrownBy(() -> bills.cancel("26-27/000001")).hasMessage("Bill 26-27/000001 is already cancelled");
        assertThatThrownBy(() -> bills.cancel("26-27/999999")).hasMessage("No bill 26-27/999999");
    }

    @Test
    void billsOnListsTheDaysBillsInNumberOrder() {
        for (int i = 0; i < 2; i++) {
            BillDraft d = draft();
            d.addProduct(DOLO, 10);
            bills.finalizeBill(d);
        }
        assertThat(bills.billsOn(TODAY)).extracting(Bill::billNo).containsExactly("26-27/000001", "26-27/000002");
        assertThat(bills.billsOn(TODAY.plusDays(1))).isEmpty();
    }

    @Test
    void cancellationsForADayAreTheBillsMadeOrCancelledThatDayWithWhenEachWasCancelled() {
        Clock yesterday = Clock.offset(CLOCK, Duration.ofDays(-1));
        BillDraft d1 = new BillDraft(batches, yesterday);
        d1.addProduct(DOLO, 10);
        Bill old = new BillService(db, batches, customers, yesterday).finalizeBill(d1);
        BillDraft d2 = draft();
        d2.addProduct(DOLO, 5);
        bills.finalizeBill(d2);   // kept
        BillDraft d3 = draft();
        d3.addProduct(DOLO, 5);
        Bill sameDay = bills.finalizeBill(d3);
        bills.cancel(old.billNo());
        bills.cancel(sameDay.billNo());
        LocalDateTime now = LocalDateTime.of(2026, 12, 17, 14, 0);
        assertThat(bills.cancellationsFor(TODAY)).extracting(x -> x.bill().billNo(), BillService.Cancellation::at)
                .containsExactly(tuple("26-27/000001", now), tuple("26-27/000003", now));
        assertThat(bills.cancellationsFor(TODAY.minusDays(1)))
                .extracting(x -> x.bill().billNo(), BillService.Cancellation::at)
                .containsExactly(tuple("26-27/000001", now));
        assertThat(bills.cancellationsFor(TODAY.plusDays(1))).isEmpty();
    }

    @Test
    void batchThatExpiredWhileOnHoldIsRefused() {
        Clock nov30 = Clock.fixed(Instant.parse("2026-11-30T10:00:00Z"), ZoneId.of("Asia/Kolkata"));
        Batch e1 = batch(batches, DOLO, "E1", "2026-11", 3020, 10);
        BillDraft d = new BillDraft(batches, nov30);
        d.addBatch(DOLO, e1, 10);
        assertThatThrownBy(() -> bills.finalizeBill(d)).hasMessage("Batch E1 expired (Exp 11/26)");
        assertThat(batches.findById(e1.id()).orElseThrow().unitsInStock()).isEqualTo(10);
    }

    @Test
    void phoneWithoutANameBillsTheKnownName() {
        customers.remember("9848012345", "Ravi Kumar");
        BillDraft d = draft();
        d.setCustomer("9848012345", "");
        d.addProduct(DOLO, 10);
        assertThat(bills.finalizeBill(d).customerName()).isEqualTo("Ravi Kumar");
        assertThat(customers.nameFor("9848012345")).contains("Ravi Kumar");
    }
}
