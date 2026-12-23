package com.medbilling.core.stock;

import static com.medbilling.core.TestData.CLOCK;
import static com.medbilling.core.TestData.DOLO;
import static com.medbilling.core.TestData.TODAY;
import static com.medbilling.core.TestData.batch;
import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.catalog.ProductRepository;
import com.medbilling.core.db.Database;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class BatchRepositoryTest {
    private final Database db = Database.inMemory();
    private final BatchRepository batches = new BatchRepository(db, CLOCK);

    BatchRepositoryTest() {
        new ProductRepository(db, CLOCK).save(DOLO);
    }

    @AfterEach
    void close() {
        db.close();
    }

    @Test
    void storesBatchesWithStickerCodesAndCountsStock() {
        Batch a = batch(batches, DOLO, "A1", "2027-01", 3020, 10);
        Batch b = batch(batches, DOLO, "B1", "2027-06", 3020, 10);
        assertThat(a.shortCode()).isEqualTo("MB0000001");
        assertThat(batches.findByShortCode("MB0000002")).contains(b);
        assertThat(batches.removeUnits(a.id(), 11)).isFalse();
        assertThat(batches.findById(a.id()).orElseThrow().unitsInStock()).isEqualTo(10);
        assertThat(batches.removeUnits(a.id(), 4)).isTrue();
        batches.addUnits(a.id(), 5);
        assertThat(batches.findById(a.id()).orElseThrow().unitsInStock()).isEqualTo(11);
        assertThat(batches.findByProductAndBatchNo(DOLO.id(), "B1")).contains(b);
        assertThat(batches.findByProduct(DOLO.id())).extracting(Batch::batchNo).containsExactly("A1", "B1");
    }

    @Test
    void sellableUnitsSkipsExpired() {
        batch(batches, DOLO, "X1", "2026-11", 3020, 10);
        batch(batches, DOLO, "X2", "2026-12", 3020, 5);
        batch(batches, DOLO, "X3", "2027-01", 3020, 7);
        assertThat(batches.sellableUnits(DOLO.id(), TODAY)).isEqualTo(12);
    }

    @Test
    void batchBelowZeroCountsAsNone() {
        Batch a = batch(batches, DOLO, "A1", "2027-01", 3020, 10);
        batch(batches, DOLO, "B1", "2027-06", 3020, 4);
        db.inTransaction(c -> c.createStatement().executeUpdate(
                "UPDATE batches SET units_in_stock = -10 WHERE id = '" + a.id() + "'"));
        assertThat(batches.sellableUnits(DOLO.id(), TODAY)).isEqualTo(4);
    }
}
