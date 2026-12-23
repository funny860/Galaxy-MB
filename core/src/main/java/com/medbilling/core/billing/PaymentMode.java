package com.medbilling.core.billing;

/** How the customer paid a bill: one mode per bill, no split payments. */
public enum PaymentMode {
    CASH("Cash"), UPI("UPI"), CARD("Card");

    private final String label;

    PaymentMode(String label) {
        this.label = label;
    }

    /** The name shown on screen and printed, as in "Paid by UPI". */
    public String label() {
        return label;
    }

    /** The stored name back as a mode; anything unknown or missing is Cash. */
    public static PaymentMode parse(String stored) {
        for (PaymentMode m : values()) {
            if (m.name().equals(stored)) {
                return m;
            }
        }
        return CASH;
    }
}
