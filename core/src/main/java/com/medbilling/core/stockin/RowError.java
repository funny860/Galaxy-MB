package com.medbilling.core.stockin;

/** A problem with one row of an invoice file; row 0 means the whole file. */
public record RowError(int rowNumber, String message) {
    public String display() {
        return rowNumber == 0 ? message : "Row " + rowNumber + ": " + message;
    }
}
