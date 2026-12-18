package com.fintech.platform.ledger.application.port.in;

import com.fintech.platform.ledger.domain.model.Direction;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The single money-movement command of the platform. */
public interface PostEntryUseCase {

    PostEntryResult post(PostEntryCommand command);

    record PostEntryCommand(
            String entryRef,
            String idempotencyKey,
            String sourceService,
            String description,
            List<PostingCommand> postings
    ) {
    }

    record PostingCommand(UUID accountId, Direction direction, long amountMinor, String currency) {
    }

    record PostEntryResult(
            UUID entryId,
            String entryRef,
            Instant postedAt,
            boolean replay,
            List<PostingOutcome> postings
    ) {
        public PostEntryResult asReplay() {
            return new PostEntryResult(entryId, entryRef, postedAt, true, postings);
        }
    }

    record PostingOutcome(
            UUID accountId,
            Direction direction,
            long amountMinor,
            String currency,
            long resultingBalanceMinor
    ) {
    }
}
