package com.medbilling.core.catalog;

/**
 * An item with its stock: {@code unitsInStock} adds up every batch, below zero ones too; {@code belowZero} when a
 * batch is below zero; {@code expiredWithStock} when an expired batch still has units.
 */
public record ItemListing(Product product, int unitsInStock, boolean belowZero, boolean expiredWithStock) {
}
