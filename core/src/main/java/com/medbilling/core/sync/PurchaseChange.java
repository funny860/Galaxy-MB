package com.medbilling.core.sync;

import com.medbilling.core.money.Money;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/** An imported invoice, as another counter needs it: the batches it touched and what each row added. */
public record PurchaseChange(UUID id, String distributor, String invoiceNo, LocalDate invoiceDate,
        LocalDateTime importedAt, List<BatchIn> batches, List<Line> lines) {
    public PurchaseChange {
        batches = List.copyOf(batches);
        lines = List.copyOf(lines);
    }

    /** A batch the invoice touched, as it was inserted or found (stock is not part of it). */
    public record BatchIn(UUID id, String shortCode, UUID productId, String batchNo, YearMonth expiry, Money mrp,
            Money purchaseRate) {
    }

    /** One invoice row: {@code units} is what the row added to its batch. */
    public record Line(int rowNo, UUID batchId, int packs, int freePacks, Money rate, int units) {
    }
}
