package com.medbilling.core.vision;

import java.util.UUID;

/**
 * An item the camera's picture looks like: how many points of its taught photo were found in the picture, in the
 * same arrangement. Only ever a suggestion for the pharmacist to confirm.
 */
public record PackSuggestion(UUID productId, int points, Strength strength) {
    /** How well the picture matched, for the pharmacist to weigh. */
    public enum Strength { STRONG, FAIR, WEAK }
}
