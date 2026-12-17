package com.medbilling.core.catalog;

import java.util.UUID;

/** An item the shop sells, in packs of {@code packSize} units. */
public record Product(UUID id, String name, String genericName, String manufacturer, String hsn, int gstBasisPoints,
        int packSize, String unit, Schedule schedule, int defaultDiscountBasisPoints) {

    public Product withGenericName(String generic) {
        return new Product(id, name, generic, manufacturer, hsn, gstBasisPoints, packSize, unit, schedule,
                defaultDiscountBasisPoints);
    }

    public Product withSchedule(Schedule newSchedule) {
        return new Product(id, name, genericName, manufacturer, hsn, gstBasisPoints, packSize, unit, newSchedule,
                defaultDiscountBasisPoints);
    }

    public Product withDefaultDiscount(int basisPoints) {
        return new Product(id, name, genericName, manufacturer, hsn, gstBasisPoints, packSize, unit, schedule,
                basisPoints);
    }

    /** The tax details an invoice gives: its GST rate, and its HSN code when it has one. */
    public Product withTax(String newHsn, int newGstBasisPoints) {
        String code = newHsn == null || newHsn.isBlank() ? hsn : newHsn.strip();
        return new Product(id, name, genericName, manufacturer, code, newGstBasisPoints, packSize, unit, schedule,
                defaultDiscountBasisPoints);
    }
}
