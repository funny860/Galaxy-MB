package com.medbilling.core.billing;

/** Prescription details the register needs for H1 and X drugs. */
public record Prescription(String patientName, String patientAddress, String doctorName, String doctorAddress) {
    public static final Prescription NONE = new Prescription("", "", "", "");
}
