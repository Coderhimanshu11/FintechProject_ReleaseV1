package com.fintech.platform.credit.domain.model;

import java.time.LocalDate;

/**
 * One row of a generated amortisation schedule, before it is persisted.
 *
 * <p>The split is carried explicitly rather than derived on read: interest and principal
 * have different tax and accounting treatment, and recomputing them later would let a
 * future change to the rounding rule silently rewrite history.
 */
public record ScheduledInstallment(int sequenceNo, LocalDate dueDate, long principalMinor,
                                   long interestMinor, long totalMinor) {
}
