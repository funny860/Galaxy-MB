package com.medbilling.core.billing;

import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.DOLO;
import static com.medbilling.core.TestData.batch;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.medbilling.core.TestData.MutableClock;
import com.medbilling.core.catalog.ProductRepository;
import com.medbilling.core.customer.CustomerRepository;
import com.medbilling.core.db.Database;
import com.medbilling.core.stock.BatchRepository;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class DraftBookTest {
    private final Database db = Database.inMemory();
    private final ProductRepository products = new ProductRepository(db, CLOCK);
    private final BatchRepository batches = new BatchRepository(db, CLOCK);
    private final CustomerRepository customers = new CustomerRepository(db, CLOCK);
    private final DraftBook book;

    DraftBookTest() {
        products.save(DOLO);
        batch(batches, DOLO, "B1", "2027-08", 3020, 15);
        book = new DraftBook(db, products, batches, CLOCK);
    }

    @AfterEach
    void close() {
        db.close();
    }

    @Test
    void openBillsShareStock() {
        BillDraft a = book.newDraft();
        a.addProduct(DOLO, 10);
        BillDraft b = book.newDraft();
        assertThatThrownBy(() -> b.addProduct(DOLO, 10)).hasMessage("Only 5 units in stock (10 on other open bills)");
        b.addProduct(DOLO, 5);
        assertThatThrownBy(() -> a.setUnits(0, 15)).hasMessage("Only 10 units in stock (5 on other open bills)");
        assertThatThrownBy(() -> book.newDraft().addProduct(DOLO, 1))
                .hasMessage("Out of stock (15 on other open bills)");
    }

    @Test
    void scannedBatchCountsOtherOpenBills() {
        BillDraft a = book.newDraft();
        a.addProduct(DOLO, 12);
        BillDraft b = book.newDraft();
        var b1 = batches.findByProductAndBatchNo(DOLO.id(), "B1").orElseThrow();
        assertThatThrownBy(() -> b.addBatch(DOLO, b1, 4)).hasMessage("Only 3 units in stock (12 on other open bills)");
    }

    @Test
    void openBillsSurviveARestartButEmptyOnesAreNotKept() {
        BillDraft a = book.newDraft();
        a.setCustomer("9848012345", "Ravi Kumar");
        a.addProduct(DOLO, 10);
        a.setLineDiscount(0, 500);
        book.newDraft(); // empty: never stored
        DraftBook reopened = new DraftBook(db, products, batches, CLOCK);
        assertThat(reopened.open()).hasSize(1);
        BillDraft r = reopened.open().get(0);
        assertThat(List.of(r.id(), r.customerPhone(), r.customerName()))
                .containsExactly(a.id(), "9848012345", "Ravi Kumar");
        assertThat(r.lines()).isEqualTo(a.lines());
        assertThat(r.createdAt()).isEqualTo(LocalDateTime.of(2026, 12, 17, 14, 0));
    }

    @Test
    void savingABillRemovesItsStoredDraft() {
        BillDraft a = book.newDraft();
        a.addProduct(DOLO, 10);
        new BillService(db, batches, customers, CLOCK).finalizeBill(a);
        assertThat(new DraftBook(db, products, batches, CLOCK).open()).isEmpty();
        book.close(a);
        assertThat(book.open()).isEmpty();
    }

    @Test
    void discardedBillIsGoneAfterRestart() {
        BillDraft a = book.newDraft();
        a.addProduct(DOLO, 10);
        book.close(a);
        assertThat(new DraftBook(db, products, batches, CLOCK).open()).isEmpty();
        assertThatCode(() -> book.close(a)).doesNotThrowAnyException();
    }

    @Test
    void labelsNameThenPhoneThenWalkIn() {
        BillDraft d = book.newDraft();
        assertThat(d.label()).isEqualTo("Walk-in");
        d.setCustomer("9848012345", "");
        assertThat(d.label()).isEqualTo("9848012345");
        d.setCustomer("9848012345", "Ravi Kumar");
        assertThat(d.label()).isEqualTo("Ravi Kumar");
    }

    @Test
    void billsUntouchedForTheLimitAreRemoved() {
        var clock = new MutableClock(CLOCK);
        var book = new DraftBook(db, products, batches, clock);
        BillDraft old = book.newDraft();
        old.addProduct(DOLO, 10);
        clock.advance(Duration.ofMinutes(30));
        BillDraft recent = book.newDraft();
        recent.addProduct(DOLO, 5);
        clock.advance(Duration.ofMinutes(31)); // old: 61 min unchanged, recent: 31
        assertThat(book.removeIdle(Duration.ofMinutes(60))).containsExactly(old);
        assertThat(book.open()).containsExactly(recent);
        assertThat(new DraftBook(db, products, batches, clock).open()).extracting(BillDraft::id)
                .containsExactly(recent.id());
        recent.addProduct(DOLO, 10); // the 10 units old held are free again
        assertThat(book.removeIdle(Duration.ZERO)).isEmpty(); // 0 = keep until saved or discarded
    }

    @Test
    void anyChangeRestartsTheIdleTime() {
        var clock = new MutableClock(CLOCK);
        var book = new DraftBook(db, products, batches, clock);
        BillDraft a = book.newDraft();
        a.addProduct(DOLO, 10);
        clock.advance(Duration.ofMinutes(50));
        a.setLineDiscount(0, 0);
        clock.advance(Duration.ofMinutes(50));
        assertThat(book.removeIdle(Duration.ofMinutes(60))).isEmpty();
        assertThat(a.updatedAt()).isEqualTo(LocalDateTime.of(2026, 12, 17, 14, 50));
    }
}
