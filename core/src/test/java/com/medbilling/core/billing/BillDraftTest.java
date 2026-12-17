package com.medbilling.core.billing;

import static com.medbilling.core.TestData.CEFIX;
import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.DOLO;
import static com.medbilling.core.TestData.METHYLPHEN;
import static com.medbilling.core.TestData.batch;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.medbilling.core.catalog.ProductRepository;
import com.medbilling.core.db.Database;
import com.medbilling.core.stock.Batch;
import com.medbilling.core.stock.BatchRepository;
import com.medbilling.core.stock.StockException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class BillDraftTest {
    private final Database db = Database.inMemory();
    private final ProductRepository products = new ProductRepository(db, CLOCK);
    private final BatchRepository batches = new BatchRepository(db, CLOCK);
    private final Batch late;
    private final BillDraft draft = new BillDraft(batches, CLOCK);

    BillDraftTest() {
        products.save(DOLO);
        batch(batches, DOLO, "E1", "2027-01", 3020, 15);
        late = batch(batches, DOLO, "L1", "2027-06", 3020, 100);
    }

    @AfterEach
    void close() {
        db.close();
    }

    @Test
    void repeatedAddsFillEarliestBatchThenSpill() {
        draft.addProduct(DOLO, 10);
        draft.addProduct(DOLO, 10);
        assertThat(draft.lines()).extracting(BillLine::batchNo, BillLine::units, BillLine::discountBasisPoints)
                .containsExactly(tuple("E1", 15, 1000), tuple("L1", 5, 1000));
        assertThatThrownBy(() -> draft.addProduct(DOLO, 200)).hasMessage("Only 95 units in stock");
    }

    @Test
    void scanningASpecificBatchMergesIntoItsLine() {
        draft.addProduct(DOLO, 20);
        draft.addBatch(DOLO, late, 10);
        assertThat(draft.lines()).extracting(BillLine::batchNo, BillLine::units)
                .containsExactly(tuple("E1", 15), tuple("L1", 15));
    }

    @Test
    void cannotSetMoreThanTheBatchHolds() {
        draft.addProduct(DOLO, 10);
        assertThatThrownBy(() -> draft.setUnits(0, 20)).isInstanceOf(StockException.class)
                .hasMessage("Only 15 units in stock");
        assertThat(draft.lines().get(0).units()).isEqualTo(10);
    }

    @Test
    void expiredBatchIsRefused() {
        Batch old = batch(batches, DOLO, "OLD", "2026-11", 3020, 10);
        assertThatThrownBy(() -> draft.addBatch(DOLO, old, 10)).hasMessage("Batch OLD expired (Exp 11/26)");
    }

    @Test
    void discountsPerLineAndForAll() {
        draft.addProduct(DOLO, 20);
        draft.setLineDiscount(1, 0);
        assertThat(draft.lines()).extracting(BillLine::discountBasisPoints).containsExactly(1000, 0);
        draft.setAllDiscounts(500);
        assertThat(draft.lines()).extracting(BillLine::discountBasisPoints).containsExactly(500, 500);
        assertThatThrownBy(() -> draft.setAllDiscounts(10001)).hasMessage("Discount must be between 0% and 100%");
    }

    @Test
    void registerDrugsNeedPrescriptionDetails() {
        products.save(CEFIX);
        batch(batches, CEFIX, "CF1", "2027-03", 10900, 50);
        draft.addProduct(CEFIX, 10);
        assertThat(draft.needsRegisterDetails()).isTrue();
        assertThat(draft.missingPrescriptionFields()).containsExactly("patient name", "doctor name", "doctor address");
        draft.setPrescription(new Prescription("Ravi Kumar", "", "Dr. Rao", "MG Road, Hyderabad"));
        assertThat(draft.missingPrescriptionFields()).isEmpty();
    }

    @Test
    void scheduleXAlsoNeedsPatientAddress() {
        products.save(METHYLPHEN);
        batch(batches, METHYLPHEN, "MP1", "2027-05", 5000, 30);
        draft.addProduct(METHYLPHEN, 10);
        assertThat(draft.missingPrescriptionFields())
                .containsExactly("patient name", "patient address", "doctor name", "doctor address");
    }

    @Test
    void customerPhoneIsNormalizedAndClearResets() {
        draft.setCustomer("+91 98480 12345", "Ravi");
        assertThat(draft.customerPhone()).isEqualTo("9848012345");
        draft.addProduct(DOLO, 10);
        draft.clear();
        assertThat(draft.isEmpty()).isTrue();
        assertThat(draft.customerPhone()).isEmpty();
    }

    @Test
    void removingALineAndTotals() {
        draft.addProduct(DOLO, 20);
        draft.removeLine(0);
        assertThat(draft.lines()).extracting(BillLine::batchNo).containsExactly("L1");
        assertThat(draft.totals().gross().paise()).isEqualTo(1510);
    }
}
