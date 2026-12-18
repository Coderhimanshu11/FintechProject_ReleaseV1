package com.fintech.platform.ledger.application.service;

import com.fintech.platform.ledger.application.port.in.PostEntryUseCase;
import com.fintech.platform.ledger.application.port.out.JournalPort;
import com.fintech.platform.ledger.domain.exception.DuplicateEntryRefException;
import com.fintech.platform.ledger.domain.exception.DuplicateWriteException;
import com.fintech.platform.ledger.domain.exception.InsufficientFundsException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Service;

/**
 * Idempotency shell around {@link PostEntryTransaction}:
 *
 * <ol>
 *   <li>Fast path — a known idempotency key returns the original result (HTTP 200).</li>
 *   <li>Race path — two concurrent requests with the same key both reach the insert;
 *       the loser's unique-constraint violation is translated into a replay lookup
 *       <em>after</em> its transaction rolled back. The DB constraint, not application
 *       logic, is what guarantees at-most-once posting.</li>
 * </ol>
 */
@Service
public class PostEntryService implements PostEntryUseCase {

    private final PostEntryTransaction transaction;
    private final JournalPort journalPort;
    private final MeterRegistry meterRegistry;
    private final Counter overdraftRejections;

    public PostEntryService(PostEntryTransaction transaction, JournalPort journalPort,
                            MeterRegistry meterRegistry) {
        this.transaction = transaction;
        this.journalPort = journalPort;
        this.meterRegistry = meterRegistry;
        this.overdraftRejections = meterRegistry.counter("ledger_overdraft_rejections_total");
    }

    @Override
    public PostEntryResult post(PostEntryCommand command) {
        if (command.idempotencyKey() != null && !command.idempotencyKey().isBlank()) {
            var existing = journalPort.findByIdempotencyKey(command.idempotencyKey());
            if (existing.isPresent()) {
                return existing.get().asReplay();
            }
        }
        try {
            PostEntryResult result = transaction.execute(command);
            meterRegistry.counter("ledger_entries_posted_total",
                    "source", command.sourceService()).increment();
            return result;
        } catch (DuplicateWriteException e) {
            // A concurrent retry can violate EITHER unique constraint first (the same
            // request duplicates both entry_ref and idempotency_key), so replay
            // recovery must not depend on which index Postgres happened to check.
            if (command.idempotencyKey() != null) {
                var winner = journalPort.findByIdempotencyKey(command.idempotencyKey());
                if (winner.isPresent()) {
                    return winner.get().asReplay();
                }
            }
            if (e.kind() == DuplicateWriteException.Kind.ENTRY_REF) {
                throw new DuplicateEntryRefException(command.entryRef());
            }
            throw e;
        } catch (InsufficientFundsException e) {
            overdraftRejections.increment();
            throw e;
        }
    }
}
