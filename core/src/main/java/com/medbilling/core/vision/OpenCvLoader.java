package com.medbilling.core.vision;

import java.util.Optional;

/**
 * Loads OpenCV's native library the first time the camera or pack recognition needs it, never at start, so billing
 * works on a PC where it cannot load.
 */
public final class OpenCvLoader {
    private static Boolean loaded;
    private static String problem;

    private OpenCvLoader() {
    }

    /** Loads the library once; empty when it is loaded, else what went wrong. */
    public static synchronized Optional<String> load() {
        if (loaded == null) {
            try {
                nu.pattern.OpenCV.loadLocally();
                loaded = true;
            } catch (Throwable e) {              // UnsatisfiedLinkError and the like: report, never crash billing
                loaded = false;
                problem = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
        }
        return loaded ? Optional.empty() : Optional.of(problem);
    }

    /** Loads the library, or says plainly that the camera cannot be used on this PC. */
    public static void require() {
        Optional<String> failed = load();
        if (failed.isPresent()) {
            throw new IllegalStateException("The camera library could not be loaded on this PC (" + failed.get()
                    + "). Scanning and typing work as usual.");
        }
    }
}
