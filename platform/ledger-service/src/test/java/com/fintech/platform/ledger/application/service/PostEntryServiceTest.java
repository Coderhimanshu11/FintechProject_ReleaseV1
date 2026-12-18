package com.fintech.platform.ledger.application.service;

import com.fintech.platform.ledger.application.port.in.PostEntryUseCase.PostEntryCommand;
import com.fintech.platform.ledger.application.port.in.PostEntryUseCase.PostEntryResult;
import com.fintech.platform.ledger.application.port.in.PostEntryUseCase.PostingCommand;
import com.fintech.platform.ledger.application.port.out.JournalPort;
import com.fintech.platform.ledger.domain.exception.DuplicateEntryRefException;
import com.fintech.platform.ledger.domain.exception.DuplicateWriteException;
import com.fintech.platform.ledger.domain.model.Direction;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostEntryServiceTest {

    @Mock
    private PostEntryTransaction transaction;
    @Mock
    private JournalPort journalPort;

    private PostEntryService service;

    private final PostEntryCommand command = new PostEntryCommand(
            "pay-001", "idem-001", "payment-service", "test",
            List.of(new PostingCommand(UUID.randomUUID(), Direction.DEBIT, 100, "USD"),
                    new PostingCommand(UUID.randomUUID(), Direction.CREDIT, 100, "USD")));

    private final PostEntryResult stored = new PostEntryResult(
            UUID.randomUUID(), "pay-001", Instant.now(), false, List.of());

    @BeforeEach
    void setUp() {
        service = new PostEntryService(transaction, journalPort, new SimpleMeterRegistry());
    }

    @Test
    void knownIdempotencyKeyShortCircuitsWithoutExecuting() {
        when(journalPort.findByIdempotencyKey("idem-001")).thenReturn(Optional.of(stored));

        PostEntryResult result = service.post(command);

        assertThat(result.replay()).isTrue();
        assertThat(result.entryId()).isEqualTo(stored.entryId());
        verify(transaction, never()).execute(any());
    }

    @Test
    void concurrentDuplicateKeyRecoversToReplay() {
        when(journalPort.findByIdempotencyKey("idem-001"))
                .thenReturn(Optional.empty())          // pre-check: not yet visible
                .thenReturn(Optional.of(stored));      // recovery: winner committed
        when(transaction.execute(command)).thenThrow(new DuplicateWriteException(
                DuplicateWriteException.Kind.IDEMPOTENCY_KEY, "idem-001"));

        PostEntryResult result = service.post(command);

        assertThat(result.replay()).isTrue();
        assertThat(result.entryId()).isEqualTo(stored.entryId());
    }

    @Test
    void entryRefViolationWithMatchingKeyStillRecoversToReplay() {
        // Postgres may report the entry_ref index before the idempotency index for the
        // same racing request — recovery must be constraint-order independent.
        when(journalPort.findByIdempotencyKey("idem-001"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(stored));
        when(transaction.execute(command)).thenThrow(new DuplicateWriteException(
                DuplicateWriteException.Kind.ENTRY_REF, "pay-001"));

        PostEntryResult result = service.post(command);

        assertThat(result.replay()).isTrue();
        assertThat(result.entryId()).isEqualTo(stored.entryId());
    }

    @Test
    void entryRefCollisionSurfacesAsConflict() {
        when(journalPort.findByIdempotencyKey("idem-001")).thenReturn(Optional.empty());
        when(transaction.execute(command)).thenThrow(new DuplicateWriteException(
                DuplicateWriteException.Kind.ENTRY_REF, "pay-001"));

        assertThatThrownBy(() -> service.post(command))
                .isInstanceOf(DuplicateEntryRefException.class);
    }

    @Test
    void freshPostPassesThrough() {
        when(journalPort.findByIdempotencyKey("idem-001")).thenReturn(Optional.empty());
        when(transaction.execute(command)).thenReturn(stored);

        assertThat(service.post(command)).isEqualTo(stored);
    }
}
