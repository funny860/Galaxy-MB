package com.medbilling.core.sync;

/** The other side holds a different shop key. */
public class WrongKeyException extends SyncException {
    public WrongKeyException() {
        super("Wrong shop key");
    }
}
