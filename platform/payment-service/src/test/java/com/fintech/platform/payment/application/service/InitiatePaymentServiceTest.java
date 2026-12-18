package com.fintech.platform.payment.application.service;

import com.fintech.platform.payment.application.port.in.InitiatePaymentUseCase.InitiatePaymentCommand;
import com.fintech.platform.payment.application.port.in.InitiatePaymentUseCase.PaymentResult;
import com.fintech.platform.payment.application.port.in.PaymentView;
import com.fintech.platform.payment.application.port.out.IdempotencyCachePort;
import com.fintech.platform.payment.application.port.out.PaymentStorePort;
import com.fintech.platform.payment.application.port.out.PaymentStorePort.DuplicateClientKeyException;
import com.fintech.platform.payment.application.port.out.PaymentStorePort.NewPayment;
import com.fintech.platform.payment.config.PaymentProperties;
import com.fintech.platform.payment.domain.model.PaymentStatus;
import com.fintech.platform.payment.domain.model.PaymentType;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InitiatePaymentServiceTest {

    private static final UUID SUSPENSE = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Mock
    private PaymentStorePort store;
    @Mock
    private IdempotencyCachePort cache;
    @Mock
    private PaymentSaga saga;

    private InitiatePaymentService service;

    private final UUID source = UUID.randomUUID();
    private final UUID destination = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        PaymentProperties properties = new PaymentProperties(SUSPENSE,
                new PaymentProperties.Recovery(30000, 30000, 50),
                new PaymentProperties.Limits(1_000_00, 5_000_00),
                new PaymentProperties.Idempotency(24),
                new PaymentProperties.Ledger("http://localhost:8081", 1000, 3000),
                new PaymentProperties.Risk(false, "http://localhost:8086", 200, 200, 50_000L),
                new PaymentProperties.Security(false, "http://localhost:8083",
                        "payment-service", "test-secret"));
        service = new InitiatePaymentService(store, cache, saga, properties,
                new SimpleMeterRegistry());
    }

    private PaymentView view(UUID id, PaymentStatus status) {
        return new PaymentView(id, "key-1", PaymentType.TRANSFER, source, destination,
                100_00, "USD", null, status, null, null, "tester",
                Instant.now(), Instant.now());
    }

    private InitiatePaymentCommand transferCommand() {
        return new InitiatePaymentCommand("key-1", PaymentType.TRANSFER, source, destination,
                100_00, "usd", null, "tester");
    }

    @Test
    void cacheHitReplaysWithoutTouchingTheSaga() {
        UUID paymentId = UUID.randomUUID();
        when(cache.lookup("key-1")).thenReturn(Optional.of(paymentId));
        when(store.findById(paymentId)).thenReturn(Optional.of(view(paymentId, PaymentStatus.COMPLETED)));

        PaymentResult result = service.initiate(transferCommand());

        assertThat(result.replay()).isTrue();
        verify(saga, never()).advance(any());
        verify(store, never()).insert(any());
    }

    @Test
    void duplicateDbKeyReplaysTheWinner() {
        UUID winnerId = UUID.randomUUID();
        when(cache.lookup(any())).thenReturn(Optional.empty());
        when(store.insert(any())).thenThrow(new DuplicateClientKeyException("key-1"));
        when(store.findByClientKey("key-1"))
                .thenReturn(Optional.of(view(winnerId, PaymentStatus.COMPLETED)));

        PaymentResult result = service.initiate(transferCommand());

        assertThat(result.replay()).isTrue();
        assertThat(result.payment().id()).isEqualTo(winnerId);
        verify(saga, never()).advance(any());
    }

    @Test
    void depositRoutesFromTheSuspenseAccount() {
        when(cache.lookup(any())).thenReturn(Optional.empty());
        when(store.insert(any())).thenAnswer(inv -> view(UUID.randomUUID(), PaymentStatus.RECEIVED));
        when(saga.advance(any())).thenAnswer(inv -> inv.getArgument(0));

        service.initiate(new InitiatePaymentCommand("key-1", PaymentType.DEPOSIT, null,
                destination, 100_00, "USD", null, "tester"));

        ArgumentCaptor<NewPayment> captor = ArgumentCaptor.forClass(NewPayment.class);
        verify(store).insert(captor.capture());
        assertThat(captor.getValue().sourceAccountId()).isEqualTo(SUSPENSE);
        assertThat(captor.getValue().destinationAccountId()).isEqualTo(destination);
    }

    @Test
    void invalidAccountCombinationsAreRejectedUpFront() {
        assertThatThrownBy(() -> service.initiate(new InitiatePaymentCommand("k",
                PaymentType.TRANSFER, source, source, 100_00, "USD", null, "t")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("differ");
        assertThatThrownBy(() -> service.initiate(new InitiatePaymentCommand("k",
                PaymentType.TRANSFER, source, null, 100_00, "USD", null, "t")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.initiate(new InitiatePaymentCommand("k",
                PaymentType.WITHDRAWAL, null, null, 100_00, "USD", null, "t")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
