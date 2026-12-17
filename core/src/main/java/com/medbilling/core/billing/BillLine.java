package com.medbilling.core.billing;

import com.medbilling.core.catalog.Product;
import com.medbilling.core.catalog.Schedule;
import com.medbilling.core.money.Money;
import com.medbilling.core.stock.Batch;
import java.time.YearMonth;
import java.util.UUID;

/** One line of a bill: a batch of an item, a quantity in loose units and a discount. */
public record BillLine(UUID productId, UUID batchId, String productName, String hsn, String batchNo, YearMonth expiry,
        int units, int packSize, String unit, Money mrp, int gstBasisPoints, int discountBasisPoints,
        Schedule schedule) {

    /** A line for the batch, starting at the item's default discount. */
    public static BillLine of(Product p, Batch b, int units) {
        return new BillLine(p.id(), b.id(), p.name(), p.hsn(), b.batchNo(), b.expiry(), units, p.packSize(), p.unit(),
                b.mrp(), p.gstBasisPoints(), p.defaultDiscountBasisPoints(), p.schedule());
    }

    public BillLine withUnits(int newUnits) {
        return new BillLine(productId, batchId, productName, hsn, batchNo, expiry, newUnits, packSize, unit, mrp,
                gstBasisPoints, discountBasisPoints, schedule);
    }

    public BillLine withDiscount(int basisPoints) {
        return new BillLine(productId, batchId, productName, hsn, batchNo, expiry, units, packSize, unit, mrp,
                gstBasisPoints, basisPoints, schedule);
    }
}
