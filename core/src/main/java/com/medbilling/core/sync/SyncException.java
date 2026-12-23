package com.medbilling.core.sync;

/** Counters could not talk; the message says why, in words for the person at the counter. */
public class SyncException extends RuntimeException {
    public SyncException(String message) {
        super(message);
    }
}
