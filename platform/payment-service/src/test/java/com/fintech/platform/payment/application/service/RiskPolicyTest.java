package com.fintech.platform.payment.application.service;

import com.fintech.platform.commons.id.Uuids;
import com.fintech.platform.payment.application.port.in.PaymentView;
import com.fintech.platform.payment.application.port.out.LedgerPort;
import com.fintech.platform.payment.application.port.out.LedgerPort.LedgerReceipt;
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

/**
 * The unavailable-risk policy: how much money the platform is willing to move blind in
 * order to stay available when the risk engine is down.
 */
@ExtendWith(MockitoExtension.class)
class RiskPolicyTest {

    private static final long FAIL_OPEN_BELOW_MINOR = 50_000L;

    @Mock
    private LedgerPort ledger;
    @Mock
    private RiskPort risk;

    private InMemoryPaymentStore store;
    private PaymentSaga saga;

    @BeforeEach
    void setUp() {
        store = new InMemoryPaymentStore();
        PaymentProperties properties = new PaymentProperties(UUID.randomUUID(),
                new PaymentProperties.Recovery(30000, 30000, 50),
                new PaymentProperties.Limits(10_000_00L, 50_000_00L),
                new PaymentProperties.Idempotency(24),
                new PaymentProperties.Ledger("http://localhost:8081", 1000, 3000),
                new PaymentProperties.Risk(true, "http://localhost:8086", 200, 200,
                        FAIL_OPEN_BELOW_MINOR),
                new PaymentProperties.Security(false, "http://localhost:8083", "id", "secret"));
        saga = new PaymentSaga(store, ledger, risk, new LimitPolicy(10_000_00L, 50_000_00L),
                Clock.fixed(Instant.parse("2026-07-26T12:00:00Z"), ZoneOffset.UTC),
                new SimpleMeterRegistry(), properties);
        lenient().when(ledger.post(any())).thenReturn(new LedgerReceipt(UUID.randomUUID()));
    }

    private PaymentView payment(long amountMinor) {
        return store.insert(new NewPayment(Uuids.v7(), "key-" + UUID.randomUUID(),
                PaymentType.TRANSFER, UUID.randomUUID(), UUID.randomUUID(), amountMinor,
                "USD", "test", "tester"));
    }

    @Test
    void rejectionBlocksThePaymentBeforeTheLedger() {
        when(risk.assess(any())).thenReturn(RiskPort.RiskDecision.REJECTED);

        PaymentView result = saga.advance(payment(1_000L));

        assertThat(result.status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(result.failureReason()).isEqualTo("RISK_REJECTED");
        verify(ledger, never()).post(any());
    }

    @Test
    void reviewFlagsButStillMovesTheMoney() {
        when(risk.assess(any())).thenReturn(RiskPort.RiskDecision.REVIEW);

        PaymentView result = saga.advance(payment(1_000L));

        assertThat(result.status()).isEqualTo(PaymentStatus.COMPLETED);
        verify(ledger).post(any());
    }

    @Test
    void smallPaymentsFailOpenWhenRiskIsUnavailable() {
        when(risk.assess(any())).thenReturn(RiskPort.RiskDecision.UNAVAILABLE);

        PaymentView result = saga.advance(payment(FAIL_OPEN_BELOW_MINOR));

        assertThat(result.status()).isEqualTo(PaymentStatus.COMPLETED);
    }

    @Test
    void largePaymentsFailClosedWhenRiskIsUnavailable() {
        when(risk.assess(any())).thenReturn(RiskPort.RiskDecision.UNAVAILABLE);

        PaymentView result = saga.advance(payment(FAIL_OPEN_BELOW_MINOR + 1));

        assertThat(result.status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(result.failureReason()).isEqualTo("RISK_UNAVAILABLE");
        verify(ledger, never()).post(any());
    }
}
