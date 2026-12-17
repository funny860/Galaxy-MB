package com.medbilling.core.settings;

/** The shop's details for receipts, and its printers. */
public record ShopProfile(String name, String addressLine, String phone, String gstin, String drugLicence,
        String receiptPrinter, int receiptWidth, String labelPrinter) {

    public static ShopProfile defaults() {
        return new ShopProfile("My Medical Store", "", "", "", "", "", 48, "");
    }
}
