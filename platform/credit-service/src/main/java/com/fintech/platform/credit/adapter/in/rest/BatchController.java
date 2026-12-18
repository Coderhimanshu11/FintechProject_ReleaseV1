package com.fintech.platform.credit.adapter.in.rest;

import com.fintech.platform.credit.application.service.InstallmentSweepJob;
import com.fintech.platform.credit.application.service.InterestAccrualJob;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;

/**
 * Batch triggers for the Kubernetes CronJobs.
 *
 * <p>In production the pod-local {@code @Scheduled} crons are disabled and these
 * endpoints are the only way the batch runs. That is deliberate: with a pod-local
 * schedule, scaling to three replicas silently triples how often the batch fires. The
 * database constraints make that safe, but "safe" is not the same as "intended", and an
 * operator should be able to answer "what charged this customer" with one answer.
 *
 * <p>Both operations are idempotent by date, so a retried CronJob, an overlapping run, or
 * a manual replay of a missed day all converge on the same state.
 *
 * <p>Not reachable from the edge: the ingress exposes {@code /v1/**} only, and the scope
 * check below is the second lock.
 */
@RestController
@RequestMapping("/internal/batch")
class BatchController {

    private final InterestAccrualJob accrualJob;
    private final InstallmentSweepJob sweepJob;
    private final Clock clock;

    BatchController(InterestAccrualJob accrualJob, InstallmentSweepJob sweepJob, Clock clock) {
        this.accrualJob = accrualJob;
        this.sweepJob = sweepJob;
        this.clock = clock;
    }

    /**
     * @param date optional — defaults to today. Passing it explicitly is how a missed day
     *             is replayed, and why the job is keyed by date rather than by "now".
     */
    @PostMapping("/accrual")
    @PreAuthorize("hasAuthority('SCOPE_credit.batch')")
    InterestAccrualJob.AccrualSummary runAccrual(
            @RequestParam(required = false) LocalDate date) {
        return accrualJob.accrueFor(date != null ? date : today());
    }

    @PostMapping("/sweep")
    @PreAuthorize("hasAuthority('SCOPE_credit.batch')")
    InstallmentSweepJob.SweepSummary runSweep(@RequestParam(required = false) LocalDate date) {
        return sweepJob.sweepAsOf(date != null ? date : today());
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), clock.getZone());
    }
}
