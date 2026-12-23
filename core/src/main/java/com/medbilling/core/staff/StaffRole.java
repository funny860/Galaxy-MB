package com.medbilling.core.staff;

/** Owners can change settings and staff, cancel bills, edit items and correct stock; staff bill and stock in. */
public enum StaffRole {
    OWNER("Owner"), STAFF("Staff");

    private final String label;

    StaffRole(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
