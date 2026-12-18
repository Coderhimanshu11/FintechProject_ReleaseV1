package com.fintech.platform.identity.domain.crypto;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.time.Instant;

/**
 * RFC 6238 TOTP (HMAC-SHA1, 30-second steps, 6 digits) — implemented against the RFC
 * and verified with its published test vectors. Verification accepts ±1 step of clock
 * drift, the standard authenticator tolerance.
 */
public final class Totp {

    public static final int DIGITS = 6;
    public static final int STEP_SECONDS = 30;
    private static final int DRIFT_STEPS = 1;
    private static final String HMAC_ALGORITHM = "HmacSHA1";

    private Totp() {
    }

    public static String codeAt(byte[] secret, Instant time) {
        return codeForCounter(secret, time.getEpochSecond() / STEP_SECONDS);
    }

    public static boolean verify(byte[] secret, String candidate, Instant time) {
        if (candidate == null || candidate.length() != DIGITS) {
            return false;
        }
        long counter = time.getEpochSecond() / STEP_SECONDS;
        for (long drift = -DRIFT_STEPS; drift <= DRIFT_STEPS; drift++) {
            if (constantTimeEquals(codeForCounter(secret, counter + drift), candidate)) {
                return true;
            }
        }
        return false;
    }

    static String codeForCounter(byte[] secret, long counter) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret, HMAC_ALGORITHM));
            byte[] hash = mac.doFinal(ByteBuffer.allocate(Long.BYTES).putLong(counter).array());
            int offset = hash[hash.length - 1] & 0x0F;
            int binary = ((hash[offset] & 0x7F) << 24)
                    | ((hash[offset + 1] & 0xFF) << 16)
                    | ((hash[offset + 2] & 0xFF) << 8)
                    | (hash[offset + 3] & 0xFF);
            return "%06d".formatted(binary % 1_000_000);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA1 unavailable", e);
        }
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a.length() != b.length()) {
            return false;
        }
        int diff = 0;
        for (int i = 0; i < a.length(); i++) {
            diff |= a.charAt(i) ^ b.charAt(i);
        }
        return diff == 0;
    }
}
