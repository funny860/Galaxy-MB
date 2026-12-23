package com.medbilling.core.stockin;

/** How many units a pack holds, and what a unit is (TAB, CAP or PCS). */
public record PackInfo(int packSize, String unit) {
}
