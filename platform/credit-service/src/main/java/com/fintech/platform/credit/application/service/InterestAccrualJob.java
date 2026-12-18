package com.fintech.platform.credit.application.service;

import com.fintech.platform.credit.application.event.CreditEvents;
import com.fintech.platform.credit.application.port.out.CreditStorePort;
import com.fintech.platform.credit.application.port.out.CreditStorePort.CreditLineRecord;
import com.fintech.platform.credit.application.port.out.CreditStorePort.OutboxEvent;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Charges one day's interest on every revolving credit line.
 *
 * <p>This job creates money out of a calculation, which makes double-execution the
 * danger. It is protected not by being careful but by a database constraint:
 * {@code UNIQUE (line_id, accrual_date)}. Two pods racing, a crash mid-run, a manual
 * rerun, a retried CronJob — all converge on exactly one accrual per line per day,
 * because the second insert loses. <em>The scheduler is never trusted for correctness.</em>
 *
 * <p>The job is keyed by <em>date</em>, not by "now", so re-running it tomorrow for
 * yesterday produces yesterday's charge rather than a duplicate of today's.
 */
@Component
public class InterestAccrualJob {

    private static final Logger log = LoggerFactory.getLogger(InterestAccrualJob.class);

    private static final BigDecimal BASIS_POINTS = BigDecimal.valueOf(10_000L);
    private static final MathContext PRECISION = new MathContext(34, RoundingMode.HALF_EVEN);
    private static final int PAGE_SIZE = 500;

    private final CreditStorePort store;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    /**
     * Zero means "never succeeded". The staleness alert reads this, and it is what makes
     * the accrual metrics trustworthy — the lesson from the ledger's drift gauge.
     */
    private final AtomicLong lastSuccessEpochSeconds = new AtomicLong(0);

    public InterestAccrualJob(CreditStorePort store, Clock clock, MeterRegistry meterRegistry) {
        this.store = store;
        this.clock = clock;
        this.meterRegistry = meterRegistry;

        Gauge.builder("credit_accrual_last_success_epoch_seconds", lastSuccessEpochSeconds,
                        AtomicLong::get)
                .description("When the accrual sweep last completed; staleness here means "
                        + "interest is silently not being charged")
                .register(meterRegistry);
    }

    /**
     * In production this runs as a Kubernetes CronJob, not on every pod (design §18):
     * a pod-local schedule means replica count silently changes how often interest is
     * charged. The constraint makes that safe rather than catastrophic, but "safe"
     * is not the same as "intended".
     */
    @Scheduled(cron = "${credit.batch.accrual-cron:0 30 0 * * *}")
    public void accrueToday() {
        accrueFor(LocalDate.ofInstant(clock.instant(), clock.getZone()));
    }

    /** Package-private and date-driven so tests can run any day without touching a clock. */
    public AccrualSummary accrueFor(LocalDate accrualDate) {
        int processed = 0;
        int duplicates = 0;
        long totalInterest = 0L;

        List<CreditLineRecord> batch;
        do {
            batch = store.findAccruableLines(accrualDate, PAGE_SIZE);
            for (CreditLineRecord line : batch) {
                long interest = dailyInterest(line);
                if (interest <= 0L) {
                    // Nothing drawn, or a rounding result below one minor unit. Recording
                    // a zero row would still be correct, but it inflates the table for no
                    // benefit; the absent row is unambiguous.
                    continue;
                }
                boolean recorded = store.recordAccrual(line.id(), accrualDate, interest,
                        new OutboxEvent(line.id().toString(), CreditEvents.INTEREST_ACCRUED_TYPE,
                                CreditEvents.VERSION,
                                new CreditEvents.InterestAccrued(line.id(), line.customerId(),
                                        accrualDate, interest, line.currency(), clock.instant())));
                if (recorded) {
                    processed++;
                    totalInterest += interest;
                } else {
                    // Already accrued for this date. Expected on a rerun, not an error.
                    duplicates++;
                }
            }
        } while (batch.size() == PAGE_SIZE);

        lastSuccessEpochSeconds.set(Instant.now(clock).getEpochSecond());
        meterRegistry.counter("credit_accrual_lines_processed_total").increment(processed);
        meterRegistry.counter("credit_accrual_duplicates_total").increment(duplicates);
        log.info("Accrual for {} complete: {} lines charged, {} already done, {} minor units",
                accrualDate, processed, duplicates, totalInterest);
        return new AccrualSummary(accrualDate, processed, duplicates, totalInterest);
    }

    /**
     * Interest on the drawn balance for one day. HALF_EVEN so a long-lived line does not
     * accumulate a rounding bias in the bank's favour.
     */
    private long dailyInterest(CreditLineRecord line) {
        if (line.drawnMinor() <= 0L) {
            return 0L;
        }
        return BigDecimal.valueOf(line.drawnMinor())
                .multiply(BigDecimal.valueOf(line.dailyRateBp()), PRECISION)
                .divide(BASIS_POINTS, PRECISION)
                .setScale(0, RoundingMode.HALF_EVEN)
                .longValueExact();
    }

    public record AccrualSummary(LocalDate accrualDate, int linesCharged, int alreadyCharged,
                                 long totalInterestMinor) {
    }
}
