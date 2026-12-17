package com.medbilling.core.scan;

import java.util.UUID;

/** What a scan turned out to be. */
public sealed interface ScanResult {
    /** A known batch: bill from exactly this batch. */
    record BatchHit(UUID batchId) implements ScanResult {
    }

    /** A known item, batch not known: bill earliest expiry first. */
    record ProductHit(UUID productId) implements ScanResult {
    }

    /** Nothing in the shop matches this code. */
    record Unknown(String code) implements ScanResult {
    }
}
