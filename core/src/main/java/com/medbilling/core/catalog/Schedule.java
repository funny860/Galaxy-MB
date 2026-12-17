package com.medbilling.core.catalog;

/** Drug schedule under the Drugs and Cosmetics Rules. */
public enum Schedule {
    NONE, H, H1, X;

    /** H, H1 and X are sold only against a prescription (shown as Rx). */
    public boolean needsPrescription() {
        return this != NONE;
    }

    /** H1 and X sales go in the register. */
    public boolean needsRegister() {
        return this == H1 || this == X;
    }

    /** X also needs the patient's address. */
    public boolean needsPatientAddress() {
        return this == X;
    }
}
