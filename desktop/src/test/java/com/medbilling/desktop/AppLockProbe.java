package com.medbilling.desktop;

import java.nio.file.Path;
import java.util.Optional;

/** A second program that tries to open the data folder; prints what it found. */
public final class AppLockProbe {
    private AppLockProbe() {
    }

    public static void main(String[] args) throws Exception {
        Optional<AppLock> lock = AppLock.acquire(Path.of(args[0]));
        System.out.println(lock.isPresent() ? "free" : "already open");
        if (lock.isPresent()) {
            lock.get().close();
        }
    }
}
