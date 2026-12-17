package com.medbilling.core.billing;

import java.util.Map;
import java.util.UUID;

/** Units per batch held on every other open bill. */
@FunctionalInterface
public interface Reservations {
    Reservations NONE = id -> Map.of();

    Map<UUID, Integer> heldByOthers(UUID draftId);
}
