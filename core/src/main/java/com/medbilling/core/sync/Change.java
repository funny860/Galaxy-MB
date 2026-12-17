package com.medbilling.core.sync;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One shared write, as logged. {@code seq} is the change's position in this database's log and means nothing on
 * another counter; {@code id} is the same everywhere.
 */
public record Change(long seq, UUID id, int counter, String kind, String entity, String body,
        LocalDateTime createdAt) {
}
