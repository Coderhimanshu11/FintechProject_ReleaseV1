package com.fintech.platform.identity.domain.crypto;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class TotpTest {

    /** RFC 6238 Appendix B seed for HMAC-SHA1: ASCII "12345678901234567890". */
    private static final byte[] RFC_SEED =
            "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

    /**
     * RFC 6238 Appendix B test vectors, truncated to the 6 digits this implementation
     * emits (the RFC table shows 8). Verifying against published vectors is the only
     * acceptable way to validate a hand-written TOTP.
     */
    @ParameterizedTest
    @CsvSource({
            "59,            287082",
            "1111111109,    081804",
            "1111111111,    050471",
            "1234567890,    005924",
            "2000000000,    279037",
            "20000000000,   353130"
    })
    void matchesRfc6238Vectors(long epochSeconds, String expectedCode) {
        assertThat(Totp.codeAt(RFC_SEED, Instant.ofEpochSecond(epochSeconds)))
                .isEqualTo(expectedCode);
    }

    @Test
    void acceptsCodesWithinOneStepOfDrift() {
        Instant now = Instant.ofEpochSecond(1_700_000_000L);
        String previousStep = Totp.codeAt(RFC_SEED, now.minusSeconds(Totp.STEP_SECONDS));
        String nextStep = Totp.codeAt(RFC_SEED, now.plusSeconds(Totp.STEP_SECONDS));

        assertThat(Totp.verify(RFC_SEED, previousStep, now)).isTrue();
        assertThat(Totp.verify(RFC_SEED, nextStep, now)).isTrue();
    }

    @Test
    void rejectsCodesBeyondDriftWindowAndMalformedInput() {
        Instant now = Instant.ofEpochSecond(1_700_000_000L);
        String staleCode = Totp.codeAt(RFC_SEED, now.minusSeconds(Totp.STEP_SECONDS * 5));

        assertThat(Totp.verify(RFC_SEED, staleCode, now)).isFalse();
        assertThat(Totp.verify(RFC_SEED, "000", now)).isFalse();
        assertThat(Totp.verify(RFC_SEED, null, now)).isFalse();
    }
}
