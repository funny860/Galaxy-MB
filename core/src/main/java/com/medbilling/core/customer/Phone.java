package com.medbilling.core.customer;

/** Indian mobile numbers, kept as 10 digits. */
public final class Phone {
    private Phone() {
    }

    /** Drops spaces, dashes, a leading +91 or 0; blank input gives "". */
    public static String normalize(String input) {
        if (input == null || input.isBlank()) {
            return "";
        }
        String digits = input.replaceAll("\\D", "");
        if (digits.length() == 12 && digits.startsWith("91")) {
            digits = digits.substring(2);
        } else if (digits.length() == 11 && digits.startsWith("0")) {
            digits = digits.substring(1);
        }
        if (digits.length() != 10) {
            throw new IllegalArgumentException("Phone number must have 10 digits");
        }
        return digits;
    }
}
