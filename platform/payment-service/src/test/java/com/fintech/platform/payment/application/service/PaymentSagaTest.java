package com.fintech.platform.payment.application.service;

import com.fintech.platform.commons.id.Uuids;
import com.fintech.platform.payment.application.event.PaymentEvents;
import com.fintech.platform.payment.application.port.in.PaymentView;
import com.fintech.platform.payment.application.port.out.LedgerPort;
import com.fintech.platform.payment.application.port.out.LedgerPort.LedgerReceipt;
import com.fintech.platform.payment.application.port.out.LedgerPort.LedgerRejectedException;
import com.fintech.platform.payment.application.port.out.LedgerPort.LedgerUnavailableException;
import com.fintech.platform.payment.application.port.out.PaymentStorePort.NewPayment;
import com.fintech.platform.payment.application.port.out.RiskPort;
import com.fintech.platform.payment.config.PaymentProperties;
import com.fintech.platform.payment.domain.model.PaymentStatus;
import com.fintech.platform.payment.domain.model.PaymentType;
import com.fintech.platform.payment.domain.service.LimitPolicy;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentSagaTest {

    @Mock
    private LedgerPort ledger;
    @Mock
    private RiskPort risk;

    private InMemoryPaymentStore store;
    private PaymentSaga saga;

    private final UUID sourceAccount = UUID.randomUUID();
    private final UUID destinationAccount = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        store = new InMemoryPaymentStore();
        saga = new PaymentSaga(store, ledger, risk, new LimitPolicy(1_000_00, 5_000_00),
                Clock.fixed(Instant.parse("2026-07-26T12:00:00Z"), ZoneOffset.UTC),
                new SimpleMeterRegistry(), testProperties());
        lenient().when(risk.assess(any())).thenReturn(RiskPort.RiskDecision.APPROVED);
    }

    private static PaymentProperties testProperties() {
        return new PaymentProperties(UUID.randomUUID(),
                new PaymentProperties.Recovery(30000, 30000, 50),
                new PaymentProperties.Limits(1_000_00, 5_000_00),
                new PaymentProperties.Idempotency(24),
                new PaymentProperties.Ledger("http://localhost:8081", 1000, 3000),
                new PaymentProperties.Risk(false, "http://localhost:8086", 200, 200, 50_000L),
                new PaymentProperties.Security(false, "http://localhost:8083", "id", "secret"));
    }

    private PaymentView newPayment(long amountMinor) {
        return store.insert(new NewPayment(Uuids.v7(), "key-" + UUID.randomUUID(),
                PaymentType.TRANSFER, sourceAccount, destinationAccount, amountMinor,
                "USD", "test", "tester"));
    }

    @Test
    void happyPathReachesCompletedAndRecordsCompletedEvent() {
        UUID entryId = UUID.randomUUID();
        when(ledger.post(any())).thenReturn(new LedgerReceipt(entryId));

        PaymentView result = saga.advance(newPayment(100_00));

        assertThat(result.status()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(result.ledgerEntryId()).isEqualTo(entryId);
        assertThat(store.recordedEvents).singleElement()
                .satisfies(e -> assertThat(e.eventType()).isEqualTo(PaymentEvents.COMPLETED_TYPE));
    }

    @Test
    void ledgerRejectionFailsTerminallyWithLedgerCode() {
        when(ledger.post(any())).thenThrow(
                new LedgerRejectedException("INSUFFICIENT_FUNDS", "insufficient"));

        PaymentView result = saga.advance(newPayment(100_00));

        assertThat(result.status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(result.failureReason()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(store.recordedEvents).singleElement()
                .satisfies(e -> assertThat(e.eventType()).isEqualTo(PaymentEvents.FAILED_TYPE));
    }

    @Test
    void ledgerOutageParksInsteadOfFailing() {
        when(ledger.post(any())).thenThrow(
                new LedgerUnavailableException("connection refused", null));

        PaymentView result = saga.advance(newPayment(100_00));

        assertThat(result.status()).isEqualTo(PaymentStatus.LEDGER_PENDING);
        assertThat(store.recordedEvents).isEmpty(); // outcome unknown, so no terminal event
    }

    @Test
    void parkedPaymentResumesToCompletion() {
        when(ledger.post(any()))
                .thenThrow(new LedgerUnavailableException("down", null))
                .thenReturn(new LedgerReceipt(UUID.randomUUID()));

        PaymentView parked = saga.advance(newPayment(100_00));
        assertThat(parked.status()).isEqualTo(PaymentStatus.LEDGER_PENDING);

        PaymentView recovered = saga.advance(parked);
        assertThat(recovered.status()).isEqualTo(PaymentStatus.COMPLETED);
    }

    @Test
    void riskRejectionFailsBeforeTouchingTheLedger() {
        when(risk.assess(any())).thenReturn(RiskPort.RiskDecision.REJECTED);

        PaymentView result = saga.advance(newPayment(100_00));

        assertThat(result.status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(result.failureReason()).isEqualTo("RISK_REJECTED");
        verify(ledger, never()).post(any());
    }

    @Test
    void limitBreachFailsBeforeTouchingTheLedger() {
        store.dailyOutflow = 4_950_00;

        PaymentView result = saga.advance(newPayment(100_00));

        assertThat(result.status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(result.failureReason()).isEqualTo("LIMIT_EXCEEDED");
        verify(ledger, never()).post(any());
    }
}
