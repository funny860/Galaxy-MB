package com.medbilling.core.stockin;

import com.medbilling.core.catalog.Product;
import com.medbilling.core.stock.Batch;

/** One invoice row matched to an item (new or known) and, when known, its batch in stock. */
public record PreviewLine(InvoiceRow row, Product product, boolean newProduct, Batch existingBatch) {
}
