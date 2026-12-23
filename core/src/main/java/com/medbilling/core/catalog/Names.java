package com.medbilling.core.catalog;

import java.util.Locale;

/** Item names compared the way a pharmacist would: case, punctuation and spacing ignored. */
public final class Names {
    private Names() {
    }

    public static String normalize(String name) {
        if (name == null) {
            return "";
        }
        return name.toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .strip();
    }
}
