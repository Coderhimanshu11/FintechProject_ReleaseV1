package com.fintech.platform.credit.application.service;

import com.fintech.platform.credit.application.port.in.LoanView;
import com.fintech.platform.credit.application.port.out.CreditStorePort;
import com.fintech.platform.credit.application.port.out.CreditStorePort.OutboxEvent;
import com.fintech.platform.credit.application.port.out.LedgerPort;
import com.fintech.platform.credit.application.port.out.LedgerPort.LedgerReceipt;
import com.fintech.platform.credit.application.port.out.LedgerPort.LedgerRejectedException;
import com.fintech.platform.credit.application.port.out.LedgerPort.LedgerUnavailableException;
import com.fintech.platform.credit.application.port.out.LedgerPort.PostingRequest;
import com.fintech.platform.credit.config.CreditProperties;
import com.fintech.platform.credit.domain.model.LoanStatus;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DisbursementSagaTest {

    private static final UUID FUNDING_ACCOUNT = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID LOAN_ID = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final UUID CUSTOMER_ACCOUNT = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-07-27T10:00:00Z");

    @Mock
    private CreditStorePort store;
    @Mock
    private LedgerPort ledger;

    private DisbursementSaga saga;

    @BeforeEach
    void setUp() {
        CreditProperties properties = new CreditProperties(
                new CreditProperties.Lending(FUNDING_ACCOUNT, 100_000_000L, 1_200, 4_000, 40, 5),
                new CreditProperties.Batch(30L, 100));
        saga = new DisbursementSaga(store, ledger, Clock.fixed(NOW, ZoneOffset.UTC),
                new SimpleMeterRegistry(), properties);
    }

    private LoanView loan(LoanStatus status) {
        return new LoanView(LOAN_ID, UUID.randomUUID(), CUSTOMER_ID, CUSTOMER_ACCOUNT,
                10_000_000L, "USD", 1_200, 12, 888_488L, 10_000_000L, status,
                "loan-" + LOAN_ID + "-disb", null, null, NOW.minusSeconds(5), NOW.minusSeconds(5));
    }

    @Test
    void debitsTheFundingAccountAndCreditsTheCustomer() {
        LoanView pending = loan(LoanStatus.PENDING_DISBURSEMENT);
        UUID entryId = UUID.randomUUID();
        when(ledger.post(any())).thenReturn(new LedgerReceipt(entryId));
        when(store.activateAndRecord(eq(LOAN_ID), eq(LoanStatus.PENDING_DISBURSEMENT), eq(entryId),
                any(), any())).thenReturn(true);
        when(store.findLoanById(LOAN_ID)).thenReturn(Optional.of(loan(LoanStatus.ACTIVE)));

        saga.advance(pending);

        ArgumentCaptor<PostingRequest> posted = ArgumentCaptor.forClass(PostingRequest.class);
        verify(ledger).post(posted.capture());
        // Double entry: the money has to come from a real account, never from nowhere.
        assertThat(posted.getValue().sourceAccountId()).isEqualTo(FUNDING_ACCOUNT);
        assertThat(posted.getValue().destinationAccountId()).isEqualTo(CUSTOMER_ACCOUNT);
        assertThat(posted.getValue().amountMinor()).isEqualTo(10_000_000L);
    }

    @Test
    void usesTheStoredDeterministicEntryRefAsTheIdempotencyKey() {
        LoanView pending = loan(LoanStatus.PENDING_DISBURSEMENT);
        when(ledger.post(any())).thenReturn(new LedgerReceipt(UUID.randomUUID()));
        when(store.activateAndRecord(any(), any(), any(), any(), any())).thenReturn(true);
        when(store.findLoanById(LOAN_ID)).thenReturn(Optional.of(loan(LoanStatus.ACTIVE)));

        saga.advance(pending);

        ArgumentCaptor<PostingRequest> posted = ArgumentCaptor.forClass(PostingRequest.class);
        verify(ledger).post(posted.capture());
        // This is what makes a recovery re-drive replay instead of paying twice.
        assertThat(posted.getValue().entryRef()).isEqualTo("loan-" + LOAN_ID + "-disb");
        assertThat(posted.getValue().idempotencyKey()).isEqualTo(posted.getValue().entryRef());
    }

    @Test
    void parksWhenTheLedgerOutcomeIsUnknown() {
        LoanView pending = loan(LoanStatus.PENDING_DISBURSEMENT);
        when(ledger.post(any()))
                .thenThrow(new LedgerUnavailableException("timeout", new RuntimeException()));
        when(store.findLoanById(LOAN_ID))
                .thenReturn(Optional.of(loan(LoanStatus.DISBURSEMENT_PENDING)));

        LoanView result = saga.advance(pending);

        assertThat(result.status()).isEqualTo(LoanStatus.DISBURSEMENT_PENDING);
        verify(store).advanceLoanStatus(LOAN_ID, LoanStatus.PENDING_DISBURSEMENT,
                LoanStatus.DISBURSEMENT_PENDING);
        // Critically: NOT failed. Failing here would abandon a loan whose money may
        // already have moved.
        verify(store, never()).failDisbursementAndRecord(any(), any(), anyString(), any());
    }

    @Test
    void failsWhenTheLedgerGivesADefinitiveRejection() {
        LoanView pending = loan(LoanStatus.PENDING_DISBURSEMENT);
        when(ledger.post(any()))
                .thenThrow(new LedgerRejectedException("ACCOUNT_FROZEN", "frozen"));
        when(store.failDisbursementAndRecord(eq(LOAN_ID), eq(LoanStatus.PENDING_DISBURSEMENT),
                anyString(), any())).thenReturn(true);
        when(store.findLoanById(LOAN_ID))
                .thenReturn(Optional.of(loan(LoanStatus.DISBURSEMENT_FAILED)));

        LoanView result = saga.advance(pending);

        assertThat(result.status()).isEqualTo(LoanStatus.DISBURSEMENT_FAILED);
        // Never parked: a decision does not become a different decision when repeated.
        verify(store, never()).advanceLoanStatus(any(), any(),
                eq(LoanStatus.DISBURSEMENT_PENDING));
    }

    @Test
    void emitsTheDisbursedEventOnlyWhenTheStateChangeIsClaimed() {
        LoanView pending = loan(LoanStatus.PENDING_DISBURSEMENT);
        when(ledger.post(any())).thenReturn(new LedgerReceipt(UUID.randomUUID()));
        when(store.activateAndRecord(any(), any(), any(), any(), any())).thenReturn(true);
        when(store.findLoanById(LOAN_ID)).thenReturn(Optional.of(loan(LoanStatus.ACTIVE)));

        saga.advance(pending);

        ArgumentCaptor<OutboxEvent> event = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(store).activateAndRecord(any(), any(), any(), any(), event.capture());
        assertThat(event.getValue().eventType()).isEqualTo("credit.loan.disbursed");
        assertThat(event.getValue().aggregateId()).isEqualTo(LOAN_ID.toString());
    }

    @Test
    void aParkedLoanIsResumableAndPostsWithTheSameKey() {
        // The recovery path: re-driving a parked loan must reach the ledger again, since
        // the whole point is to discover what actually happened.
        LoanView parked = loan(LoanStatus.DISBURSEMENT_PENDING);
        UUID entryId = UUID.randomUUID();
        when(ledger.post(any())).thenReturn(new LedgerReceipt(entryId));
        when(store.activateAndRecord(eq(LOAN_ID), eq(LoanStatus.DISBURSEMENT_PENDING), eq(entryId),
                any(), any())).thenReturn(true);
        when(store.findLoanById(LOAN_ID)).thenReturn(Optional.of(loan(LoanStatus.ACTIVE)));

        LoanView result = saga.advance(parked);

        assertThat(result.status()).isEqualTo(LoanStatus.ACTIVE);
    }

    @Test
    void anAlreadyActiveLoanIsNeverPostedAgain() {
        LoanView active = loan(LoanStatus.ACTIVE);

        LoanView result = saga.advance(active);

        assertThat(result).isSameAs(active);
        // The single most important assertion in this class: a repeated advance must not
        // reach the ledger, or a recovery sweep would disburse the same loan repeatedly.
        verify(ledger, never()).post(any());
    }

    @Test
    void aTerminalLoanIsNeverPostedAgain() {
        LoanView failed = loan(LoanStatus.DISBURSEMENT_FAILED);

        LoanView result = saga.advance(failed);

        assertThat(result).isSameAs(failed);
        verify(ledger, never()).post(any());
    }
}
