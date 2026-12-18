package com.fintech.platform.identity.domain.crypto;

/**
 * RFC 4648 Base32 (upper-case alphabet, no padding) — the encoding authenticator apps
 * expect for TOTP secrets. Implemented locally: ~30 lines beats a dependency on the
 * platform's most security-sensitive service.
 */
public final class Base32 {

    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    private Base32() {
    }

    public static String encode(byte[] data) {
        StringBuilder out = new StringBuilder((data.length * 8 + 4) / 5);
        int buffer = 0;
        int bitsInBuffer = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xFF);
            bitsInBuffer += 8;
            while (bitsInBuffer >= 5) {
                bitsInBuffer -= 5;
                out.append(ALPHABET.charAt((buffer >>> bitsInBuffer) & 0x1F));
            }
        }
        if (bitsInBuffer > 0) {
            out.append(ALPHABET.charAt((buffer << (5 - bitsInBuffer)) & 0x1F));
        }
        return out.toString();
    }

    public static byte[] decode(String encoded) {
        String normalized = encoded.trim().toUpperCase().replace("=", "");
        byte[] out = new byte[normalized.length() * 5 / 8];
        int buffer = 0;
        int bitsInBuffer = 0;
        int index = 0;
        for (char c : normalized.toCharArray()) {
            int value = ALPHABET.indexOf(c);
            if (value < 0) {
                throw new IllegalArgumentException("Invalid Base32 character: " + c);
            }
            buffer = (buffer << 5) | value;
            bitsInBuffer += 5;
            if (bitsInBuffer >= 8) {
                bitsInBuffer -= 8;
                out[index++] = (byte) ((buffer >>> bitsInBuffer) & 0xFF);
            }
        }
        return out;
    }
}
