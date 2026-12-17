package com.medbilling.core.stock;

/** Not enough sellable stock for what was asked. */
public class StockException extends RuntimeException {
    public StockException(String message) {
        super(message);
    }
}
