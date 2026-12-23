package com.medbilling.core.print;

import com.medbilling.core.catalog.Product;
import com.medbilling.core.stock.Batch;

/** Stickers to print for one batch. */
public record StickerJob(Product product, Batch batch, int copies) {
}
