package com.fintech.platform.notification.application.service;

import com.fintech.platform.notification.application.port.in.NotificationView;
import com.fintech.platform.notification.application.port.out.NotificationStorePort;
import com.fintech.platform.notification.domain.model.NotificationStatus;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Sends everything whose time has come — freshly created messages, deferred quiet-hours
 * messages, and failed messages whose backoff has elapsed.
 *
 * <p>Unlike credit's accrual this runs pod-local rather than as a CronJob, and that is
 * safe for a specific reason: each row carries its own {@code next_attempt_at} and the
 * status CAS means two pods racing on the same row produce one send, not two. Duplicate
 * pods contend; they cannot double-send.
 *
 * <p>One notification's failure never stops the sweep. A single poison message blocking
 * the queue would delay every other customer's mail behind it.
 */
@Component
public class DeliverySweepJob {

    private static final Logger log = LoggerFactory.getLogger(DeliverySweepJob.class);
    private static final int BATCH_SIZE = 200;

    private final NotificationStorePort store;
    private final NotificationDispatcher dispatcher;
    private final Clock clock;
    private final MeterRegistry meterRegistry;
    private final AtomicLong pendingCount = new AtomicLong(0);

    public DeliverySweepJob(NotificationStorePort store, NotificationDispatcher dispatcher,
                            Clock clock, MeterRegistry meterRegistry) {
        this.store = store;
        this.dispatcher = dispatcher;
        this.clock = clock;
        this.meterRegistry = meterRegistry;

        Gauge.builder("notification_pending_current", pendingCount, AtomicLong::get)
                .description("Notifications awaiting delivery or retry")
                .register(meterRegistry);
    }

    @Scheduled(fixedDelayString = "${notification.sweep.interval-ms:5000}")
    public void sweep() {
        runSweep();
    }

    /** Package-visible and clock-driven so tests can drive it without waiting. */
    public int runSweep() {
        List<NotificationView> due = store.findDue(clock.instant(), BATCH_SIZE);
        pendingCount.set(store.countByStatus(NotificationStatus.PENDING));
        if (due.isEmpty()) {
            return 0;
        }

        int dispatched = 0;
        for (NotificationView notification : due) {
            try {
                dispatcher.dispatch(notification);
                dispatched++;
            } catch (RuntimeException e) {
                // Log and continue: the next tick retries this row, whereas letting the
                // exception escape would abandon the rest of the batch.
                meterRegistry.counter("notification_sweep_errors_total").increment();
                log.error("Dispatch failed for notification {}; will retry",
                        notification.id(), e);
            }
        }
        log.debug("Sweep dispatched {} of {} due notifications", dispatched, due.size());
        return dispatched;
    }
}
