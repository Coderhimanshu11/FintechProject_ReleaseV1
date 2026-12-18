package com.fintech.platform.credit.application.service;

import com.fintech.platform.credit.application.port.out.CreditStorePort;
import com.fintech.platform.credit.domain.model.InstallmentStatus;
import com.fintech.platform.credit.config.CreditProperties;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Moves installments through their time-driven statuses: SCHEDULED → DUE on the due date,
 * and DUE/PARTIAL → OVERDUE once the grace period has elapsed.
 *
 * <p>Both transitions are expressed as set-based updates bounded by date, which makes
 * them naturally idempotent: running the sweep twice on the same day moves zero extra
 * rows the second time, because the rows are no longer in the source status.
 *
 * <p>The grace period is configuration, not a constant. "How late is late" is a business
 * and often regulatory decision, and changing it must not require a code review.
 */
@Component
public class InstallmentSweepJob {

    private static final Logger log = LoggerFactory.getLogger(InstallmentSweepJob.class);

    private static final int BATCH_LIMIT = 5_000;

    private final CreditStorePort store;
    private final Clock clock;
    private final int gracePeriodDays;
    private final AtomicLong overdueCount = new AtomicLong(0);

    public InstallmentSweepJob(CreditStorePort store, Clock clock, CreditProperties properties,
                               MeterRegistry meterRegistry) {
        this.store = store;
        this.clock = clock;
        this.gracePeriodDays = properties.lending().gracePeriodDays();

        Gauge.builder("credit_overdue_installments", overdueCount, AtomicLong::get)
                .description("Installments past their grace period")
                .register(meterRegistry);
    }

    @Scheduled(cron = "${credit.batch.sweep-cron:0 0 1 * * *}")
    public void sweep() {
        sweepAsOf(LocalDate.ofInstant(clock.instant(), clock.getZone()));
    }

    public SweepSummary sweepAsOf(LocalDate today) {
        int becameDue = store.markInstallments(
                InstallmentStatus.SCHEDULED, InstallmentStatus.DUE, today, BATCH_LIMIT);

        // Only rows whose due date is older than the grace window. Comparing against
        // "today" alone would mark an installment overdue the moment it fell due.
        LocalDate overdueCutoff = today.minusDays(gracePeriodDays);
        int becameOverdue = store.markInstallments(
                InstallmentStatus.DUE, InstallmentStatus.OVERDUE, overdueCutoff, BATCH_LIMIT);
        int partialOverdue = store.markInstallments(
                InstallmentStatus.PARTIAL, InstallmentStatus.OVERDUE, overdueCutoff, BATCH_LIMIT);

        overdueCount.set(store.countInstallmentsByStatus(InstallmentStatus.OVERDUE));

        log.info("Installment sweep for {}: {} due, {} overdue (grace {} days)",
                today, becameDue, becameOverdue + partialOverdue, gracePeriodDays);
        return new SweepSummary(today, becameDue, becameOverdue + partialOverdue);
    }

    public record SweepSummary(LocalDate asOf, int becameDue, int becameOverdue) {
    }
}
