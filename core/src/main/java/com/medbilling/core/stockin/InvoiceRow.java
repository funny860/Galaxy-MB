package com.medbilling.core.stockin;

import com.medbilling.core.money.Money;
import java.time.YearMonth;

/** One item line of a distributor's invoice, as read from the file. */
public record InvoiceRow(int rowNumber, String name, String manufacturer, int packSize, String unit, String batchNo,
        YearMonth expiry, int packs, int freePacks, Money mrp, Money rate, String hsn, int gstBasisPoints) {
}
