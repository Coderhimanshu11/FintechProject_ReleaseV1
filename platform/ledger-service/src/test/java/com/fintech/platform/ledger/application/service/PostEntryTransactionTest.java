package com.fintech.platform.ledger.application.service;

import com.fintech.platform.ledger.application.port.in.PostEntryUseCase.PostEntryCommand;
import com.fintech.platform.ledger.application.port.in.PostEntryUseCase.PostEntryResult;
import com.fintech.platform.ledger.application.port.in.PostEntryUseCase.PostingCommand;
import com.fintech.platform.ledger.application.port.out.AccountPort;
import com.fintech.platform.ledger.application.port.out.BalancePort;
import com.fintech.platform.ledger.application.port.out.JournalPort;
import com.fintech.platform.ledger.application.port.out.OutboxPort;
import com.fintech.platform.ledger.domain.exception.AccountNotFoundException;
import com.fintech.platform.ledger.domain.exception.InsufficientFundsException;
import com.fintech.platform.ledger.domain.model.AccountStatus;
import com.fintech.platform.ledger.domain.model.AccountType;
import com.fintech.platform.ledger.domain.model.Direction;
import com.fintech.platform.ledger.domain.model.LedgerAccount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostEntryTransactionTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final Instant NOW = Instant.parse("2026-07-26T10:00:00Z");

    @Mock
    private AccountPort accountPort;
    @Mock
    private BalancePort balancePort;
    @Mock
    private JournalPort journalPort;
    @Mock
    private OutboxPort outboxPort;

    private PostEntryTransaction transaction;

    private final UUID suspenseId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        transaction = new PostEntryTransaction(accountPort, balancePort, journalPort,
                outboxPort, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private LedgerAccount suspense() {
        return new LedgerAccount(suspenseId, "LA0000000000000001", "system",
                AccountType.SUSPENSE, USD, AccountStatus.ACTIVE, true, NOW);
    }

    private LedgerAccount customer() {
        return new LedgerAccount(customerId, "LA0000000000000002", "cust-1",
                AccountType.LIABILITY, USD, AccountStatus.ACTIVE, false, NOW);
    }

    private PostEntryCommand depositCommand(long amountMinor) {
        return new PostEntryCommand("pay-001", "idem-001", "payment-service", "deposit",
                List.of(new PostingCommand(suspenseId, Direction.DEBIT, amountMinor, "USD"),
                        new PostingCommand(customerId, Direction.CREDIT, amountMinor, "USD")));
    }

    @Test
    void postsBalancedEntryAndEmitsOneEventPerLeg() {
        when(accountPort.findAllByIds(any())).thenReturn(List.of(suspense(), customer()));
        Map<UUID, Long> balances = new LinkedHashMap<>();
        balances.put(suspenseId, 0L);
        balances.put(customerId, 0L);
        when(balancePort.lockBalancesInOrder(any())).thenReturn(balances);

        PostEntryResult result = transaction.execute(depositCommand(100_00));

        assertThat(result.replay()).isFalse();
        assertThat(result.postings()).hasSize(2);
        assertThat(result.postings().get(0).resultingBalanceMinor()).isEqualTo(-100_00);
        assertThat(result.postings().get(1).resultingBalanceMinor()).isEqualTo(100_00);

        verify(journalPort).saveEntry(any(), anyList());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<UUID, Long>> balanceCaptor = ArgumentCaptor.forClass(Map.class);
        verify(balancePort).updateBalances(balanceCaptor.capture(), any(), any());
        assertThat(balanceCaptor.getValue())
                .containsEntry(suspenseId, -100_00L)
                .containsEntry(customerId, 100_00L);

        ArgumentCaptor<List<OutboxPort.OutboxMessage>> outboxCaptor =
                ArgumentCaptor.forClass(List.class);
        verify(outboxPort).append(outboxCaptor.capture());
        assertThat(outboxCaptor.getValue()).hasSize(2);
        assertThat(outboxCaptor.getValue().get(1).aggregateId())
                .isEqualTo(customerId.toString());
    }

    @Test
    void overdraftOnNonNegativeAccountAbortsBeforeAnyWrite() {
        when(accountPort.findAllByIds(any())).thenReturn(List.of(suspense(), customer()));
        Map<UUID, Long> balances = new LinkedHashMap<>();
        balances.put(suspenseId, 0L);
        balances.put(customerId, 50_00L);
        when(balancePort.lockBalancesInOrder(any())).thenReturn(balances);

        PostEntryCommand withdrawal = new PostEntryCommand("pay-002", null, "payment-service",
                "withdrawal", List.of(
                new PostingCommand(customerId, Direction.DEBIT, 100_00, "USD"),
                new PostingCommand(suspenseId, Direction.CREDIT, 100_00, "USD")));

        assertThatThrownBy(() -> transaction.execute(withdrawal))
                .isInstanceOf(InsufficientFundsException.class);
        verify(journalPort, never()).saveEntry(any(), anyList());
        verify(outboxPort, never()).append(anyList());
    }

    @Test
    void unknownAccountIsRejected() {
        when(accountPort.findAllByIds(any())).thenReturn(List.of(suspense()));
        assertThatThrownBy(() -> transaction.execute(depositCommand(10_00)))
                .isInstanceOf(AccountNotFoundException.class);
    }
}
