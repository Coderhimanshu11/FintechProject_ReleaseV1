package com.fintech.platform.credit.adapter.out.persistence;

import com.fintech.platform.credit.application.port.out.CustomerProfilePort;
import com.fintech.platform.credit.application.port.out.ProcessedEventPort;
import com.fintech.platform.credit.domain.model.LoanStatus;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

interface CustomerProfileJpaRepository extends JpaRepository<CustomerProfileEntity, UUID> {
}

interface ProcessedEventJpaRepository extends JpaRepository<ProcessedEventEntity, UUID> {
}

/**
 * Reads the local customer projection and owns event-claim bookkeeping.
 *
 * <p>An unknown customer reads as "not verified" rather than throwing. That is the safe
 * default in both directions: a customer whose event has not arrived yet cannot borrow,
 * which is a delay, whereas defaulting to verified would extend credit on no evidence.
 */
@Component
class CustomerProfileAdapter implements CustomerProfilePort, ProcessedEventPort {

    private static final List<LoanStatus> COMMITTED =
            List.of(LoanStatus.ACTIVE, LoanStatus.DEFAULTED, LoanStatus.DISBURSEMENT_PENDING);

    private final CustomerProfileJpaRepository profiles;
    private final ProcessedEventJpaRepository processedEvents;
    private final LoanJpaRepository loans;

    CustomerProfileAdapter(CustomerProfileJpaRepository profiles,
                           ProcessedEventJpaRepository processedEvents, LoanJpaRepository loans) {
        this.profiles = profiles;
        this.processedEvents = processedEvents;
        this.loans = loans;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isKycVerified(UUID customerId) {
        return profiles.findById(customerId)
                .map(CustomerProfileEntity::kycVerified)
                .orElse(false);
    }

    @Override
    @Transactional(readOnly = true)
    public long monthlyIncomeMinor(UUID customerId) {
        return profiles.findById(customerId)
                .map(CustomerProfileEntity::monthlyIncomeMinor)
                .orElse(0L);
    }

    @Override
    @Transactional(readOnly = true)
    public long existingMonthlyObligationsMinor(UUID customerId) {
        // Summed from this service's own loans rather than an external call: credit is
        // the authority on what it has already lent.
        return loans.findByCustomerIdOrderByCreatedAtDesc(customerId).stream()
                .map(LoanEntity::toView)
                .filter(loan -> COMMITTED.contains(loan.status()))
                .mapToLong(loan -> loan.emiMinor())
                .sum();
    }

    @Override
    @Transactional
    public void upsert(UUID customerId, boolean kycVerified, long monthlyIncomeMinor, Instant now) {
        profiles.findById(customerId).ifPresentOrElse(
                existing -> existing.apply(kycVerified, monthlyIncomeMinor, now),
                () -> profiles.save(new CustomerProfileEntity(customerId, kycVerified,
                        monthlyIncomeMinor, now)));
    }

    /**
     * REQUIRES_NEW so the claim commits independently of the handler. If the claim shared
     * the handler's transaction, a handler failure would roll the claim back and the event
     * would be reprocessed — which is correct here, but the boundary is made explicit
     * rather than accidental.
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claim(UUID eventId, String consumer, Instant now) {
        try {
            processedEvents.saveAndFlush(new ProcessedEventEntity(eventId, consumer, now));
            return true;
        } catch (DataIntegrityViolationException e) {
            return false;
        }
    }
}
