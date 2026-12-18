package com.fintech.platform.credit.application.port.in;

import com.fintech.platform.credit.domain.model.InstallmentStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record InstallmentView(UUID id, UUID loanId, int sequenceNo, LocalDate dueDate,
                              long principalMinor, long interestMinor, long totalMinor,
                              long paidMinor, InstallmentStatus status, Instant paidAt) {

    /** What is still owed on this installment; never negative. */
    public long outstandingMinor() {
        return Math.max(0L, totalMinor - paidMinor);
    }
}
