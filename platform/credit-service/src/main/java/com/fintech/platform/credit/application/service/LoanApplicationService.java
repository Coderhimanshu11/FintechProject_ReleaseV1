package com.fintech.platform.credit.application.service;

import com.fintech.platform.commons.id.Uuids;
import com.fintech.platform.credit.application.event.CreditEvents;
import com.fintech.platform.credit.application.port.in.ApplicationView;
import com.fintech.platform.credit.application.port.in.ApplyForLoanUseCase;
import com.fintech.platform.credit.application.port.out.CreditStorePort;
import com.fintech.platform.credit.application.port.out.CreditStorePort.DuplicateClientKeyException;
import com.fintech.platform.credit.application.port.out.CreditStorePort.NewApplication;
import com.fintech.platform.credit.application.port.out.CreditStorePort.OutboxEvent;
import com.fintech.platform.credit.application.port.out.CustomerProfilePort;
import com.fintech.platform.credit.application.port.out.IdempotencyCachePort;
import com.fintech.platform.credit.config.CreditProperties;
import com.fintech.platform.credit.domain.exception.ApplicationNotFoundException;
import com.fintech.platform.credit.domain.exception.IllegalStateTransitionException;
import com.fintech.platform.credit.domain.model.ApplicationStatus;
import com.fintech.platform.credit.domain.model.EligibilityDecision;
import com.fintech.platform.credit.domain.service.AmortisationCalculator;
import com.fintech.platform.credit.domain.service.EligibilityPolicy;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

/**
 * Submission and underwriting.
 *
 * <p>Idempotency is layered exactly as in payment-service: Redis is a fast path that may
 * lie or vanish, and the database unique constraint is the source of truth. The recovery
 * branch below re-reads by client key after a constraint violation, so two concurrent
 * submissions of the same key both return the <em>same</em> application rather than one
 * of them getting a 409.
 */
@Service
public class LoanApplicationService implements ApplyForLoanUseCase {

    private static final Logger log = LoggerFactory.getLogger(LoanApplicationService.class);

    private final CreditStorePort store;
    private final IdempotencyCachePort cache;
    private final CustomerProfilePort profiles;
    private final EligibilityPolicy eligibility;
    private final CreditProperties properties;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    public LoanApplicationService(CreditStorePort store, IdempotencyCachePort cache,
                                  CustomerProfilePort profiles, EligibilityPolicy eligibility,
                                  CreditProperties properties, Clock clock,
                                  MeterRegistry meterRegistry) {
        this.store = store;
        this.cache = cache;
        this.profiles = profiles;
        this.eligibility = eligibility;
        this.properties = properties;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
    }

    @Override
    public ApplicationResult apply(ApplyCommand command) {
        Optional<ApplicationView> cached = cache.lookup(command.idempotencyKey())
                .flatMap(store::findApplicationById);
        if (cached.isPresent()) {
            return new ApplicationResult(cached.get(), true);
        }

        int rateBp = properties.lending().defaultAnnualRateBp();
        // The EMI is computed before the decision because debt-to-income needs it: the
        // question is whether the customer can afford *this* loan, not the principal.
        long proposedEmi = AmortisationCalculator.monthlyPayment(
                command.principalMinor(),
                AmortisationCalculator.monthlyRate(rateBp),
                command.termMonths());

        ApplicationView application;
        try {
            application = store.insertApplication(new NewApplication(
                    Uuids.v7(), command.idempotencyKey(), command.customerId(),
                    command.principalMinor(), command.currency(), command.termMonths(),
                    rateBp, proposedEmi, ApplicationStatus.RECEIVED, command.requestedBy()));
        } catch (DuplicateClientKeyException e) {
            // Lost the race against a concurrent identical request. The winner's row is
            // the answer; returning 409 here would punish a client for a correct retry.
            ApplicationView existing = store.findApplicationByClientKey(command.idempotencyKey())
                    .orElseThrow(() -> e);
            cache.remember(command.idempotencyKey(), existing.id());
            return new ApplicationResult(existing, true);
        }

        cache.remember(command.idempotencyKey(), application.id());
        meterRegistry.counter("credit_applications_total", "outcome", "received").increment();
        return new ApplicationResult(underwrite(application), false);
    }

    /**
     * Applies the rule table and records the decision with its reason.
     *
     * <p>The decision and its outbox event commit together, so a customer is never told
     * "approved" by an event that the database does not agree with.
     */
    private ApplicationView underwrite(ApplicationView application) {
        UUID customerId = application.customerId();
        EligibilityDecision decision = eligibility.evaluate(
                profiles.isKycVerified(customerId),
                application.principalMinor(),
                profiles.monthlyIncomeMinor(customerId),
                profiles.existingMonthlyObligationsMinor(customerId),
                application.proposedEmiMinor(),
                // No live risk call on this path: underwriting is not latency-critical,
                // and a snapshot is what keeps the audit trail stable (design §4).
                riskScoreSnapshot(application));

        ApplicationStatus next = decision.approved()
                ? ApplicationStatus.APPROVED
                : ApplicationStatus.REJECTED;

        OutboxEvent event = decision.approved()
                ? new OutboxEvent(application.id().toString(), CreditEvents.APPROVED_TYPE,
                CreditEvents.VERSION,
                new CreditEvents.LoanApproved(application.id(), customerId,
                        application.principalMinor(), application.currency(),
                        application.termMonths(), application.annualRateBp(),
                        application.proposedEmiMinor(), clock.instant()))
                : new OutboxEvent(application.id().toString(), CreditEvents.REJECTED_TYPE,
                CreditEvents.VERSION,
                new CreditEvents.LoanRejected(application.id(), customerId,
                        decision.reasonCode(), decision.reason(), clock.instant()));

        boolean claimed = store.recordDecision(application.id(), ApplicationStatus.RECEIVED, next,
                decision.reasonCode(), decision.reason(), null, event);
        if (claimed) {
            meterRegistry.counter("credit_applications_total",
                    "outcome", next.name().toLowerCase()).increment();
            log.info("Application {} {}: {}", application.id(), next, decision.reasonCode());
        }
        return reload(application.id());
    }

    /**
     * Placeholder for the intelligence-service score. Returns the neutral midpoint until
     * the credit scoring model exists — deliberately not a random or optimistic value,
     * so the rule table alone decides and nothing pretends to be a model (design §23).
     */
    private int riskScoreSnapshot(ApplicationView application) {
        return 50;
    }

    private ApplicationView reload(UUID applicationId) {
        return store.findApplicationById(applicationId)
                .orElseThrow(() -> new ApplicationNotFoundException(applicationId));
    }
}
