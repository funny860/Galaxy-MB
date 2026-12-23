package com.medbilling.core.stock;

/** Units taken from one batch. */
public record Allocation(Batch batch, int units) {
}
