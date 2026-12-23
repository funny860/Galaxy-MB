package com.medbilling.core.staff;

import java.util.UUID;

/** Someone who works the counter; {@code pinHash} is a salted hash from {@link Pins}, never the PIN. */
public record Staff(UUID id, String name, StaffRole role, String pinHash) {
    public boolean isOwner() {
        return role == StaffRole.OWNER;
    }
}
