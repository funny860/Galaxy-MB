package com.medbilling.core.sync;

import java.time.LocalDateTime;

/** A counter that joined this main counter; {@code lastSeen} is null until its first sync. */
public record CounterInfo(int number, String name, LocalDateTime lastSeen) {
}
