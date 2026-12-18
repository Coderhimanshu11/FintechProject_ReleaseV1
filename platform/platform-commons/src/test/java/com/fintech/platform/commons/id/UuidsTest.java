package com.fintech.platform.commons.id;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class UuidsTest {

    @Test
    void producesVersion7VariantIetf() {
        UUID id = Uuids.v7();
        assertThat(id.version()).isEqualTo(7);
        assertThat(id.variant()).isEqualTo(2);
    }

    @Test
    void timestampPrefixIsMonotonicAcrossMilliseconds() throws InterruptedException {
        UUID first = Uuids.v7();
        Thread.sleep(3);
        UUID second = Uuids.v7();
        long firstTs = first.getMostSignificantBits() >>> 16;
        long secondTs = second.getMostSignificantBits() >>> 16;
        assertThat(secondTs).isGreaterThanOrEqualTo(firstTs);
    }

    @Test
    void idsAreUnique() {
        assertThat(Uuids.v7()).isNotEqualTo(Uuids.v7());
    }
}
