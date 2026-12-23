package com.medbilling.core.stock;

/** Why a batch's stock was corrected by hand. */
public enum CorrectionReason {
    DAMAGED("Damaged"),
    EXPIRED("Expired"),
    COUNT_CORRECTION("Count correction"),
    RETURNED_TO_DISTRIBUTOR("Returned to distributor"),
    OTHER("Other");

    private final String label;

    CorrectionReason(String label) {
        this.label = label;
    }

    /** As shown on screen. */
    public String label() {
        return label;
    }
}
