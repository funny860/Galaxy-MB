package com.medbilling.core.stock;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A batch's stock changed by hand. {@code delta} is what is added (negative: taken off); {@code unitsBefore} is the
 * stock the counter showed when it was made. Other counters apply the delta, so corrections made on two counters at
 * once both count. {@code madeBy} is the name of who was signed in, as bills keep it; "" for nobody (logins off,
 * corrections made before names were kept, or sent by a counter that does not send names yet).
 */
public record StockCorrection(UUID id, UUID batchId, int unitsBefore, int delta, CorrectionReason reason, String note,
        LocalDateTime createdAt, String madeBy) {

    public StockCorrection {
        madeBy = madeBy == null ? "" : madeBy;
    }

    public int unitsAfter() {
        return unitsBefore + delta;
    }
}
