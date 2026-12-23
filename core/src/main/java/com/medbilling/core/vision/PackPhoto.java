package com.medbilling.core.vision;

import java.time.LocalDateTime;
import java.util.UUID;

/** A photo of an item's pack, taught at a counter so the camera can suggest the item; JPEG at most 640 px wide. */
public record PackPhoto(UUID id, UUID productId, byte[] jpeg, LocalDateTime createdAt) {
}
