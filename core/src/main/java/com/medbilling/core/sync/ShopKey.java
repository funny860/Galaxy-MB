package com.medbilling.core.sync;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Locale;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** The shop key: 16 letters and digits that are hard to mix up, shown in groups of four. */
public final class ShopKey {
    static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int LENGTH = 16;
    private static final String WRONG_LENGTH = "The shop key has 16 letters and digits";
    private static final byte[] SALT = "medbilling-shop-key-v1".getBytes(StandardCharsets.UTF_8);
    private static final int ITERATIONS = 120_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private ShopKey() {
    }

    public static String generate() {
        StringBuilder key = new StringBuilder(LENGTH);
        for (int i = 0; i < LENGTH; i++) {
            key.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return key.toString();
    }

    /** Reads a key as typed: any case, with or without spaces and dashes. */
    public static String normalize(String typed) {
        String key = (typed == null ? "" : typed).toUpperCase(Locale.ROOT).replace(" ", "").replace("-", "");
        if (key.length() != LENGTH || !key.chars().allMatch(ch -> ALPHABET.indexOf(ch) >= 0)) {
            throw new IllegalArgumentException(WRONG_LENGTH);
        }
        return key;
    }

    /** ABCD-EFGH-JKLM-NPQR. */
    public static String display(String key) {
        StringBuilder shown = new StringBuilder();
        for (int i = 0; i < key.length(); i += 4) {
            if (i > 0) {
                shown.append('-');
            }
            shown.append(key, i, Math.min(i + 4, key.length()));
        }
        return shown.toString();
    }

    /** The AES key both sides seal with; takes about a tenth of a second, so keep the result. */
    public static SecretKey derive(String key) {
        try {
            PBEKeySpec spec = new PBEKeySpec(key.toCharArray(), SALT, ITERATIONS, 256);
            byte[] bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            spec.clearPassword();
            return new SecretKeySpec(bytes, "AES");
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Could not derive the shop key", e);
        }
    }
}
