package com.fintech.platform.credit.application.port.in;

import com.fintech.platform.credit.domain.model.ApplicationStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * A loan application, including its decision reason.
 *
 * <p>{@code decisionReason} is part of the read model on purpose: the customer is
 * entitled to know why they were declined, and the same string is what an auditor sees.
 */
public record ApplicationView(UUID id, UUID customerId, long principalMinor, String currency,
                              int termMonths, int annualRateBp, ApplicationStatus status,
                              String decisionReasonCode, String decisionReason, Integer riskScore,
                              long proposedEmiMinor, UUID loanId,
                              Instant createdAt, Instant updatedAt) {
}
