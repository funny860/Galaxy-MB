package com.medbilling.core.catalog;

/** Which items the Items screen lists. */
public enum ItemFilter {
    ALL("All"),
    BELOW_ZERO("Stock below zero"),
    EXPIRED_WITH_STOCK("Expired with stock");

    private final String label;

    ItemFilter(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
