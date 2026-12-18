package com.fintech.platform.commons.id;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * UUIDv7 generator (RFC 9562): 48-bit Unix-millisecond timestamp prefix followed by
 * random bits. Time-ordered ids keep B-tree indexes append-mostly, which matters for
 * write-heavy tables like the ledger journal — random v4 ids fragment the index.
 */
public final class Uuids {

    private Uuids() {
    }

    public static UUID v7() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        long timestampMillis = System.currentTimeMillis();
        long msb = ((timestampMillis & 0xFFFF_FFFF_FFFFL) << 16)   // 48-bit timestamp
                | 0x7000L                                          // version 7
                | (random.nextLong() & 0x0FFFL);                   // 12 random bits
        long lsb = (random.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL)    // 62 random bits
                | 0x8000_0000_0000_0000L;                          // IETF variant
        return new UUID(msb, lsb);
    }
}
