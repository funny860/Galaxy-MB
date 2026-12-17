package com.medbilling.core.scan;

import java.time.YearMonth;

/** What a GS1 code on a pack says: product (GTIN), and often batch and expiry. */
public record Gs1Data(String gtin, String batchNo, YearMonth expiry) {
}
