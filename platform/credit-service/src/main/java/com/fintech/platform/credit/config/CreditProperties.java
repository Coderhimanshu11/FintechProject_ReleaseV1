package com.fintech.platform.credit.config;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.UUID;

/**
 * Product and policy configuration.
 *
 * <p>These are business decisions, not code decisions: the maximum principal and the
 * debt-to-income ceiling change when the credit committee says so, and should never
 * require a code review to move. Validation is applied at startup so a malformed value
 * fails the deployment instead of the first customer.
 */
@Validated
@ConfigurationProperties(prefix = "credit")
public record CreditProperties(@NotNull Lending lending, @NotNull Batch batch) {

    public record Lending(
            /*
             * The bank's own funding account in the ledger. Disbursement debits this and
             * credits the customer — double entry means the money must come from a real
             * account, not from nowhere.
             */
            @NotNull UUID fundingAccountId,
            @Positive long maxPrincipalMinor,
            @Positive int defaultAnnualRateBp,
            @Positive int maxDebtToIncomeBp,
            @PositiveOrZero int minRiskScore,
            /* Days after the due date before an installment is treated as overdue. */
            @PositiveOrZero int gracePeriodDays) {
    }

    public record Batch(
            /* How long a loan may sit parked before the recovery job re-drives it. */
            @Positive long recoveryAfterSeconds,
            @Positive int claimBatchSize) {
    }
}
