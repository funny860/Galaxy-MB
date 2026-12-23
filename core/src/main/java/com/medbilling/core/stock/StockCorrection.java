package com.medbilling.core.stock;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A batch's stock changed by hand. {@code delta} is what is added (negative: taken off); {@code unitsBefore} is the
 * stock the counter showed when it was made. Other counters apply the delta, so corrections made on two counters at
 * once both count.
 */
public record StockCorrection(UUID id, UUID batchId, int unitsBefore, int delta, CorrectionReason reason, String note,
        LocalDateTime createdAt) {

    public int unitsAfter() {
        return unitsBefore + delta;
    }
}
