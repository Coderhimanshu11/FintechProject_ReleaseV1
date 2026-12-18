package com.fintech.platform.payment.application.service;

import com.fintech.platform.commons.id.Uuids;
import com.fintech.platform.payment.application.port.in.InitiatePaymentUseCase;
import com.fintech.platform.payment.application.port.in.PaymentView;
import com.fintech.platform.payment.application.port.out.IdempotencyCachePort;
import com.fintech.platform.payment.application.port.out.PaymentStorePort;
import com.fintech.platform.payment.application.port.out.PaymentStorePort.DuplicateClientKeyException;
import com.fintech.platform.payment.application.port.out.PaymentStorePort.NewPayment;
import com.fintech.platform.payment.config.PaymentProperties;
import com.fintech.platform.payment.domain.model.PaymentType;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

/**
 * Entry point of the money-movement command: layered idempotency (Redis fast path →
 * DB unique constraint), suspense-account resolution per payment type, then hands the
 * fresh payment to the saga.
 */
@Service
public class InitiatePaymentService implements InitiatePaymentUseCase {

    private final PaymentStorePort store;
    private final IdempotencyCachePort idempotencyCache;
    private final PaymentSaga saga;
    private final PaymentProperties properties;
    private final MeterRegistry meterRegistry;

    public InitiatePaymentService(PaymentStorePort store, IdempotencyCachePort idempotencyCache,
                                  PaymentSaga saga, PaymentProperties properties,
                                  MeterRegistry meterRegistry) {
        this.store = store;
        this.idempotencyCache = idempotencyCache;
        this.saga = saga;
        this.properties = properties;
        this.meterRegistry = meterRegistry;
    }

    @Override
    public PaymentResult initiate(InitiatePaymentCommand command) {
        Accounts accounts = resolveAccounts(command);

        Optional<PaymentView> cached = idempotencyCache.lookup(command.clientIdempotencyKey())
                .flatMap(store::findById);
        if (cached.isPresent()) {
            return new PaymentResult(cached.get(), true);
        }

        PaymentView fresh;
        try {
            fresh = store.insert(new NewPayment(Uuids.v7(), command.clientIdempotencyKey(),
                    command.type(), accounts.source(), accounts.destination(),
                    command.amountMinor(), command.currency().toUpperCase(),
                    command.description(), command.requestedBy()));
        } catch (DuplicateClientKeyException e) {
            PaymentView winner = store.findByClientKey(command.clientIdempotencyKey())
                    .orElseThrow(() -> e);
            return new PaymentResult(winner, true);
        }
        idempotencyCache.remember(command.clientIdempotencyKey(), fresh.id());
        meterRegistry.counter("payment_initiated_total", "type", command.type().name()).increment();

        return new PaymentResult(saga.advance(fresh), false);
    }

    private Accounts resolveAccounts(InitiatePaymentCommand command) {
        UUID suspense = properties.suspenseAccountId();
        return switch (command.type()) {
            case TRANSFER -> {
                require(command.sourceAccountId() != null && command.destinationAccountId() != null,
                        "TRANSFER requires sourceAccountId and destinationAccountId");
                require(!command.sourceAccountId().equals(command.destinationAccountId()),
                        "source and destination must differ");
                yield new Accounts(command.sourceAccountId(), command.destinationAccountId());
            }
            case DEPOSIT -> {
                require(command.destinationAccountId() != null, "DEPOSIT requires destinationAccountId");
                yield new Accounts(suspense, command.destinationAccountId());
            }
            case WITHDRAWAL -> {
                require(command.sourceAccountId() != null, "WITHDRAWAL requires sourceAccountId");
                yield new Accounts(command.sourceAccountId(), suspense);
            }
        };
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }

    private record Accounts(UUID source, UUID destination) {
    }
}
