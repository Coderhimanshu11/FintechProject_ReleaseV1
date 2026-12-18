package com.fintech.platform.ledger.application.service;

import com.fintech.platform.ledger.application.port.in.LedgerQueries;
import com.fintech.platform.ledger.application.port.in.LedgerQueries.DriftRow;
import com.fintech.platform.ledger.application.port.in.LedgerQueries.ReconReport;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReconciliationMetricsTest {

    @Mock
    private LedgerQueries queries;

    private SimpleMeterRegistry registry;
    private ReconciliationMetrics metrics;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        metrics = new ReconciliationMetrics(queries, registry);
    }

    private double gauge(String name) {
        return registry.get(name).gauge().value();
    }

    @Test
    void reportsUnknownUntilTheFirstSweepCompletes() {
        // Not zero. A dashboard that shows "0 drift" before anything has been checked
        // is asserting the books are correct on no evidence at all.
        assertThat(gauge("ledger_recon_drift_accounts")).isEqualTo(-1);
        assertThat(gauge("ledger_recon_journal_imbalance_minor")).isEqualTo(-1);
        assertThat(gauge("ledger_recon_last_success_epoch_seconds")).isZero();
    }

    @Test
    void publishesZeroDriftForBalancedBooks() {
        when(queries.recon()).thenReturn(new ReconReport(125_000L, 125_000L, true, List.of()));

        metrics.reconcile();

        assertThat(gauge("ledger_recon_drift_accounts")).isZero();
        assertThat(gauge("ledger_recon_journal_imbalance_minor")).isZero();
        assertThat(gauge("ledger_recon_last_success_epoch_seconds")).isPositive();
    }

    @Test
    void publishesDriftingAccountCountAndImbalance() {
        DriftRow row = new DriftRow(UUID.randomUUID(), 75_001L, 75_000L);
        when(queries.recon()).thenReturn(new ReconReport(125_000L, 124_000L, false, List.of(row)));

        metrics.reconcile();

        assertThat(gauge("ledger_recon_drift_accounts")).isEqualTo(1);
        assertThat(gauge("ledger_recon_journal_imbalance_minor")).isEqualTo(1_000);
    }

    @Test
    void reportsImbalanceAsMagnitudeRegardlessOfDirection() {
        // Credits exceeding debits is exactly as broken as the reverse; the alert
        // threshold is "> 0", so a signed value would silently pass half the time.
        when(queries.recon()).thenReturn(new ReconReport(124_000L, 125_000L, false, List.of()));

        metrics.reconcile();

        assertThat(gauge("ledger_recon_journal_imbalance_minor")).isEqualTo(1_000);
    }

    @Test
    void keepsLastKnownValuesWhenTheSweepFails() {
        when(queries.recon())
                .thenReturn(new ReconReport(125_000L, 124_000L, false,
                        List.of(new DriftRow(UUID.randomUUID(), 1L, 0L))))
                .thenThrow(new IllegalStateException("database unreachable"));

        metrics.reconcile();
        double driftAfterSuccess = gauge("ledger_recon_drift_accounts");
        double staleTimestamp = gauge("ledger_recon_last_success_epoch_seconds");

        metrics.reconcile();

        // The failure must not be reported as "no drift": unknown is not clean, and
        // resetting to zero here would silence the page-severity alert during an outage.
        assertThat(gauge("ledger_recon_drift_accounts")).isEqualTo(driftAfterSuccess);
        assertThat(gauge("ledger_recon_journal_imbalance_minor")).isEqualTo(1_000);
        // The success timestamp does not advance, so the staleness alert takes over.
        assertThat(gauge("ledger_recon_last_success_epoch_seconds")).isEqualTo(staleTimestamp);
    }

    @Test
    void doesNotPropagateSweepFailures() {
        when(queries.recon()).thenThrow(new IllegalStateException("database unreachable"));

        // A throwing @Scheduled method kills the schedule with fixedDelay, which would
        // turn one transient database blip into permanently frozen metrics.
        metrics.reconcile();

        assertThat(gauge("ledger_recon_drift_accounts")).isEqualTo(-1);
    }
}
