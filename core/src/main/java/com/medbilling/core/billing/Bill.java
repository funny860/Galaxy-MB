package com.medbilling.core.billing;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** A saved bill. */
public record Bill(UUID id, String billNo, LocalDateTime createdAt, String customerPhone, String customerName,
        Prescription prescription, List<BillLine> lines, BillTotals totals, boolean cancelled) {
    public Bill {
        lines = List.copyOf(lines);
    }
}
