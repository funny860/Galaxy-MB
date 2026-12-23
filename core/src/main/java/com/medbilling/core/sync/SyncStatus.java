package com.medbilling.core.sync;

import java.time.LocalDateTime;

/** How this counter's last sync went; {@code problem} is empty when connected. */
public record SyncStatus(boolean connected, LocalDateTime lastContact, int unsentBills, String problem) {
}
