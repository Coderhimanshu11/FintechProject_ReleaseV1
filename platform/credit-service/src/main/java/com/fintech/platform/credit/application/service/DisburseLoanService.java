package com.fintech.platform.credit.application.service;

import com.fintech.platform.commons.id.Uuids;
import com.fintech.platform.credit.application.port.in.ApplicationView;
import com.fintech.platform.credit.application.port.in.DisburseLoanUseCase;
import com.fintech.platform.credit.application.port.in.LoanView;
import com.fintech.platform.credit.application.port.out.CreditStorePort;
import com.fintech.platform.credit.application.port.out.CreditStorePort.NewLoan;
import com.fintech.platform.credit.application.port.out.CustomerProfilePort;
import com.fintech.platform.credit.domain.exception.ApplicationNotFoundException;
import com.fintech.platform.credit.domain.exception.IllegalStateTransitionException;
import com.fintech.platform.credit.domain.exception.NotEligibleException;
import com.fintech.platform.credit.domain.model.ApplicationStatus;
import com.fintech.platform.credit.domain.model.ScheduledInstallment;
import com.fintech.platform.credit.domain.service.AmortisationCalculator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Creates the loan and its schedule, then hands off to the saga.
 *
 * <p>Split from {@link DisbursementSaga} on purpose: this is the entry point that decides
 * <em>whether</em> a loan may be created, while the saga owns the money movement and is
 * driven both from here and from the recovery job. Keeping them separate means the
 * recovery path cannot accidentally re-run eligibility or regenerate a schedule.
 *
 * <p>The schedule is generated exactly once, here, and stored. It is never recomputed on
 * read — a later change to the rounding rule must not silently rewrite an existing
 * customer's obligations (design §23).
 */
@Service
public class DisburseLoanService implements DisburseLoanUseCase {

    private static final Logger log = LoggerFactory.getLogger(DisburseLoanService.class);

    private final CreditStorePort store;
    private final CustomerProfilePort profiles;
    private final DisbursementSaga saga;
    private final Clock clock;

    public DisburseLoanService(CreditStorePort store, CustomerProfilePort profiles,
                               DisbursementSaga saga, Clock clock) {
        this.store = store;
        this.profiles = profiles;
        this.saga = saga;
        this.clock = clock;
    }

    @Override
    public LoanView disburse(DisburseCommand command) {
        ApplicationView application = store.findApplicationById(command.applicationId())
                .orElseThrow(() -> new ApplicationNotFoundException(command.applicationId()));

        // Already disbursed? Return the existing loan rather than creating a second one.
        // The UNIQUE constraint on application_id would stop it anyway; this makes the
        // retry return 200 with the right body instead of a constraint violation.
        if (application.status() == ApplicationStatus.DISBURSED) {
            return store.findLoanByApplicationId(application.id())
                    .map(saga::advance)
                    .orElseThrow(() -> new IllegalStateException(
                            "application " + application.id() + " is DISBURSED with no loan"));
        }
        if (application.status() != ApplicationStatus.APPROVED) {
            throw new IllegalStateTransitionException("application", application.status(),
                    ApplicationStatus.DISBURSED);
        }

        // Re-check KYC at the pivot. Approval and disbursement can be days apart, and
        // verification can be revoked in between (design §8, F8).
        if (!profiles.isKycVerified(application.customerId())) {
            throw new NotEligibleException("KYC_NOT_VERIFIED",
                    "Identity verification is no longer valid for this customer");
        }

        UUID loanId = Uuids.v7();
        LocalDate firstDue = LocalDate.ofInstant(clock.instant(), clock.getZone()).plusMonths(1);
        List<ScheduledInstallment> schedule = AmortisationCalculator.generate(
                application.principalMinor(), application.annualRateBp(),
                application.termMonths(), firstDue);

        // Deterministic: the same loan always produces the same ref, which is what makes
        // the ledger deduplicate a re-drive instead of paying twice.
        String entryRef = "loan-" + loanId + "-disb";

        LoanView loan = store.createLoanWithSchedule(new NewLoan(loanId, application.id(),
                application.customerId(), command.disbursementAccountId(),
                application.principalMinor(), application.currency(), application.annualRateBp(),
                application.termMonths(), schedule.getFirst().totalMinor(), entryRef), schedule);

        log.info("Loan {} created for application {} with {} installments",
                loanId, application.id(), schedule.size());
        return saga.advance(loan);
    }
}
