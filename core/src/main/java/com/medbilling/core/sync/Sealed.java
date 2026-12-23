package com.medbilling.core.sync;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Encrypts and signs what counters send each other: a random 12-byte nonce, then AES-GCM output with a 128-bit
 * tag. The purpose is bound in as associated data, so a message sealed for one use can't be replayed as another.
 */
public final class Sealed {
    private static final int NONCE = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private Sealed() {
    }

    public static byte[] seal(SecretKey key, String purpose, byte[] plain) {
        byte[] nonce = new byte[NONCE];
        RANDOM.nextBytes(nonce);
        try {
            Cipher cipher = cipher(Cipher.ENCRYPT_MODE, key, purpose, nonce);
            byte[] body = cipher.doFinal(plain);
            byte[] sealed = Arrays.copyOf(nonce, NONCE + body.length);
            System.arraycopy(body, 0, sealed, NONCE, body.length);
            return sealed;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Could not seal", e);
        }
    }

    /** Opens what {@link #seal} made; anything sealed with another key or purpose, or tampered with, is refused. */
    public static byte[] open(SecretKey key, String purpose, byte[] sealed) {
        if (sealed.length < NONCE + TAG_BITS / 8) {
            throw new WrongKeyException();
        }
        try {
            Cipher cipher = cipher(Cipher.DECRYPT_MODE, key, purpose, Arrays.copyOf(sealed, NONCE));
            return cipher.doFinal(sealed, NONCE, sealed.length - NONCE);
        } catch (AEADBadTagException e) {
            throw new WrongKeyException();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Could not open", e);
        }
    }

    private static Cipher cipher(int mode, SecretKey key, String purpose, byte[] nonce)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, nonce));
        cipher.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
        return cipher;
    }
}
