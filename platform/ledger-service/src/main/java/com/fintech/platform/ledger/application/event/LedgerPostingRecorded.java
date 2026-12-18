package com.fintech.platform.ledger.application.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Published contract, one event per posting leg, keyed by {@code accountId} for
 * per-account ordering (see design doc §6). Additive changes only within v1.
 */
public record LedgerPostingRecorded(
        UUID entryId,
        String entryRef,
        UUID accountId,
        String direction,
        long amountMinor,
        String currency,
        long resultingBalanceMinor,
        Instant postedAt
) {
    public static final String TYPE = "ledger.posting.recorded";
    public static final int VERSION = 1;
}
