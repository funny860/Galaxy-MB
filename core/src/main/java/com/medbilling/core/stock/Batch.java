package com.medbilling.core.stock;

import com.medbilling.core.money.Money;
import java.time.YearMonth;
import java.util.UUID;

/** One batch of an item, with its own expiry, MRP and stock in loose units. */
public record Batch(UUID id, String shortCode, UUID productId, String batchNo, YearMonth expiry, Money mrp,
        Money purchaseRate, int unitsInStock) {
}
