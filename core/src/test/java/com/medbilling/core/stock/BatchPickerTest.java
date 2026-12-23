package com.medbilling.core.stock;

import static com.medbilling.core.TestData.TODAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.medbilling.core.money.Money;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BatchPickerTest {
    private final UUID product = UUID.randomUUID();
    private final Batch b1 = batch("B1", "2027-03", 5);
    private final Batch b2 = batch("B2", "2026-12", 10);
    private final Batch b3 = batch("B3", "2026-11", 50);

    @Test
    void earliestExpiryFirstSpillingIntoTheNext() {
        assertThat(BatchPicker.pick(List.of(b1, b2, b3), 12, Map.of(), TODAY))
                .containsExactly(new Allocation(b2, 10), new Allocation(b1, 2));
    }

    @Test
    void unitsOnOtherOpenBillsCountAsUsed() {
        assertThat(BatchPicker.pick(List.of(b1, b2, b3), 7, Map.of(b2.id(), 8), TODAY))
                .containsExactly(new Allocation(b2, 2), new Allocation(b1, 5));
        assertThatThrownBy(() -> BatchPicker.pick(List.of(b1, b2, b3), 8, Map.of(b2.id(), 8), TODAY))
                .isInstanceOf(StockException.class).hasMessage("Only 7 units in stock");
    }

    @Test
    void expiredAndEmpty() {
        assertThatThrownBy(() -> BatchPicker.pick(List.of(b3), 3, Map.of(), TODAY))
                .hasMessage("Only expired stock (Exp 11/26)");
        assertThatThrownBy(() -> BatchPicker.pick(List.of(), 1, Map.of(), TODAY)).hasMessage("Out of stock");
    }

    @Test
    void batchesBelowZeroAreSkipped() {
        Batch negative = batch("N1", "2026-12", -10);
        assertThat(BatchPicker.pick(List.of(negative, b1), 5, Map.of(), TODAY))
                .containsExactly(new Allocation(b1, 5));
    }

    private Batch batch(String no, String expiry, int units) {
        return new Batch(UUID.randomUUID(), "MB-" + no, product, no, YearMonth.parse(expiry), Money.ofPaise(3020),
                Money.ZERO, units);
    }
}
