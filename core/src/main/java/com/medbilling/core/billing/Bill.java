package com.medbilling.core.billing;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** A saved bill: how it was paid, and who made it ("" when nobody was signed in). */
public record Bill(UUID id, String billNo, LocalDateTime createdAt, String customerPhone, String customerName,
        Prescription prescription, List<BillLine> lines, BillTotals totals, boolean cancelled,
        PaymentMode paymentMode, String billedBy) {
    public Bill {
        lines = List.copyOf(lines);
        paymentMode = paymentMode == null ? PaymentMode.CASH : paymentMode;   // bills from before payment modes
        billedBy = billedBy == null ? "" : billedBy;
    }

    /** A cash bill made with nobody signed in. */
    public Bill(UUID id, String billNo, LocalDateTime createdAt, String customerPhone, String customerName,
            Prescription prescription, List<BillLine> lines, BillTotals totals, boolean cancelled) {
        this(id, billNo, createdAt, customerPhone, customerName, prescription, lines, totals, cancelled,
                PaymentMode.CASH, "");
    }
}
