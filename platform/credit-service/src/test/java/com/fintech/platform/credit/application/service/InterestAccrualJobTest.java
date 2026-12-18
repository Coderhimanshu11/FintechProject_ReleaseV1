package com.fintech.platform.credit.application.service;

import com.fintech.platform.credit.application.port.out.CreditStorePort;
import com.fintech.platform.credit.application.port.out.CreditStorePort.CreditLineRecord;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InterestAccrualJobTest {

    private static final Instant NOW = Instant.parse("2026-07-27T00:30:00Z");
    private static final LocalDate ACCRUAL_DATE = LocalDate.of(2026, 7, 27);
    private static final UUID LINE_ID = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();

    @Mock
    private CreditStorePort store;

    private SimpleMeterRegistry registry;
    private InterestAccrualJob job;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        job = new InterestAccrualJob(store, Clock.fixed(NOW, ZoneOffset.UTC), registry);
    }

    private CreditLineRecord line(long drawnMinor, int dailyRateBp) {
        return new CreditLineRecord(LINE_ID, CUSTOMER_ID, 50_000_000L, drawnMinor, dailyRateBp,
                "USD");
    }

    @Test
    void chargesInterestOnTheDrawnBalance() {
        // 1,000,000 minor units at 5 bp/day = 1,000,000 * 5 / 10,000 = 500.
        when(store.findAccruableLines(eq(ACCRUAL_DATE), anyInt()))
                .thenReturn(List.of(line(1_000_000L, 5)))
                .thenReturn(List.of());
        when(store.recordAccrual(eq(LINE_ID), eq(ACCRUAL_DATE), anyLong(), any())).thenReturn(true);

        InterestAccrualJob.AccrualSummary summary = job.accrueFor(ACCRUAL_DATE);

        ArgumentCaptor<Long> interest = ArgumentCaptor.forClass(Long.class);
        verify(store).recordAccrual(eq(LINE_ID), eq(ACCRUAL_DATE), interest.capture(), any());
        assertThat(interest.getValue()).isEqualTo(500L);
        assertThat(summary.linesCharged()).isEqualTo(1);
        assertThat(summary.totalInterestMinor()).isEqualTo(500L);
    }

    @Test
    void treatsAnAlreadyChargedLineAsSuccessNotFailure() {
        when(store.findAccruableLines(eq(ACCRUAL_DATE), anyInt()))
                .thenReturn(List.of(line(1_000_000L, 5)))
                .thenReturn(List.of());
        // The UNIQUE (line_id, accrual_date) constraint lost the race — another pod or an
        // earlier run already charged this line. That is the batch being idempotent.
        when(store.recordAccrual(any(), any(), anyLong(), any())).thenReturn(false);

        InterestAccrualJob.AccrualSummary summary = job.accrueFor(ACCRUAL_DATE);

        assertThat(summary.linesCharged()).isZero();
        assertThat(summary.alreadyCharged()).isEqualTo(1);
        assertThat(summary.totalInterestMinor()).isZero();
    }

    @Test
    void skipsLinesWithNothingDrawn() {
        when(store.findAccruableLines(eq(ACCRUAL_DATE), anyInt()))
                .thenReturn(List.of(line(0L, 5)))
                .thenReturn(List.of());

        job.accrueFor(ACCRUAL_DATE);

        // A zero row would be arithmetically correct and operationally useless: it
        // inflates the table without recording any obligation.
        verify(store, never()).recordAccrual(any(), any(), anyLong(), any());
    }

    @Test
    void skipsWhenRoundingFallsBelowOneMinorUnit() {
        // 100 minor units at 1 bp/day = 0.01, which rounds to zero. Charging nothing is
        // correct; recording a zero charge is noise.
        when(store.findAccruableLines(eq(ACCRUAL_DATE), anyInt()))
                .thenReturn(List.of(line(100L, 1)))
                .thenReturn(List.of());

        job.accrueFor(ACCRUAL_DATE);

        verify(store, never()).recordAccrual(any(), any(), anyLong(), any());
    }

    @Test
    void roundsHalfEvenSoLongLivedLinesDoNotDriftInTheBanksFavour() {
        // 5,000 at 5 bp = 2.5 exactly. HALF_UP would give 3 every single day, quietly
        // over-charging; HALF_EVEN gives 2.
        when(store.findAccruableLines(eq(ACCRUAL_DATE), anyInt()))
                .thenReturn(List.of(line(5_000L, 5)))
                .thenReturn(List.of());
        when(store.recordAccrual(any(), any(), anyLong(), any())).thenReturn(true);

        job.accrueFor(ACCRUAL_DATE);

        ArgumentCaptor<Long> interest = ArgumentCaptor.forClass(Long.class);
        verify(store).recordAccrual(any(), any(), interest.capture(), any());
        assertThat(interest.getValue()).isEqualTo(2L);
    }

    @Test
    void publishesTheAccrualEventForEachChargedLine() {
        when(store.findAccruableLines(eq(ACCRUAL_DATE), anyInt()))
                .thenReturn(List.of(line(1_000_000L, 5)))
                .thenReturn(List.of());
        when(store.recordAccrual(any(), any(), anyLong(), any())).thenReturn(true);

        job.accrueFor(ACCRUAL_DATE);

        ArgumentCaptor<CreditStorePort.OutboxEvent> event =
                ArgumentCaptor.forClass(CreditStorePort.OutboxEvent.class);
        verify(store).recordAccrual(any(), any(), anyLong(), event.capture());
        assertThat(event.getValue().eventType()).isEqualTo("credit.line.interest_accrued");
    }

    @Test
    void recordsALastSuccessTimestampForTheStalenessAlert() {
        when(store.findAccruableLines(any(), anyInt())).thenReturn(List.of());

        assertThat(gauge()).isZero();   // never run
        job.accrueFor(ACCRUAL_DATE);

        // Interest silently not being charged is revenue loss and a wrong customer
        // balance, so the staleness of this job needs its own signal.
        assertThat(gauge()).isEqualTo(NOW.getEpochSecond());
    }

    @Test
    void accruesForTheGivenDateNotTheCurrentOne() {
        LocalDate backdated = LocalDate.of(2026, 7, 20);
        when(store.findAccruableLines(eq(backdated), anyInt())).thenReturn(List.of());

        InterestAccrualJob.AccrualSummary summary = job.accrueFor(backdated);

        // Keyed by date, so re-running yesterday's charge produces yesterday's row
        // rather than a duplicate of today's.
        assertThat(summary.accrualDate()).isEqualTo(backdated);
        verify(store).findAccruableLines(eq(backdated), anyInt());
    }

    private double gauge() {
        return registry.get("credit_accrual_last_success_epoch_seconds").gauge().value();
    }
}
