package com.medbilling.core.sync;

import javax.crypto.SecretKey;

/** Derives a shop key once and keeps it until the key text changes. */
final class KeyCache {
    private String text;
    private SecretKey key;

    /** The derived key, or null when no usable key is stored. */
    synchronized SecretKey get(String keyText) {
        if (keyText == null || keyText.isEmpty()) {
            return null;
        }
        if (!keyText.equals(text)) {
            key = ShopKey.derive(keyText);
            text = keyText;
        }
        return key;
    }
}
