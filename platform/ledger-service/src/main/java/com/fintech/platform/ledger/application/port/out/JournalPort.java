package com.fintech.platform.ledger.application.port.out;

import com.fintech.platform.ledger.application.port.in.PostEntryUseCase.PostEntryResult;
import com.fintech.platform.ledger.application.port.in.PostEntryUseCase.PostingOutcome;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JournalPort {

    /**
     * Persists the journal entry and its postings, flushing eagerly so uniqueness
     * violations surface here (translated to {@code DuplicateWriteException}) rather
     * than at commit.
     */
    void saveEntry(NewEntry entry, List<PostingOutcome> postings);

    /** Reconstructs a previously posted result for idempotent replay. */
    Optional<PostEntryResult> findByIdempotencyKey(String idempotencyKey);

    record NewEntry(UUID id, String entryRef, String idempotencyKey,
                    String sourceService, String description, Instant postedAt) {
    }
}
