package com.fintech.platform.credit.domain.service;

import com.fintech.platform.credit.domain.exception.InvalidLoanTermsException;
import com.fintech.platform.credit.domain.model.ScheduledInstallment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AmortisationCalculatorTest {

    private static final LocalDate FIRST_DUE = LocalDate.of(2026, 3, 1);

    @Test
    void matchesAHandComputedSchedule() {
        // 100,000.00 over 12 months at 12% nominal (1% monthly).
        // Standard EMI = 8884.88 -> 888488 minor units.
        List<ScheduledInstallment> schedule =
                AmortisationCalculator.generate(10_000_000L, 1_200, 12, FIRST_DUE);

        assertThat(schedule).hasSize(12);
        // First installment: interest = 1% of 100,000.00 = 1000.00
        assertThat(schedule.getFirst().interestMinor()).isEqualTo(100_000L);
        assertThat(schedule.getFirst().totalMinor()).isEqualTo(888_488L);
        assertThat(schedule.getFirst().dueDate()).isEqualTo(FIRST_DUE);
        assertThat(schedule.getLast().dueDate()).isEqualTo(FIRST_DUE.plusMonths(11));
    }

    @ParameterizedTest(name = "principal={0} rateBp={1} term={2}")
    @CsvSource({
            "10000000, 1200, 12",
            "10000000, 1200, 360",
            "999999,   1799, 37",
            "100000,   1,    24",
            "12345678, 2450, 60",
            "500000,   0,    7",      // interest-free
            "1,        0,    1",      // smallest possible loan
            "999999999999, 850, 240", // large principal, no overflow
    })
    void principalComponentsAlwaysSumToTheExactPrincipal(long principal, int rateBp, int term) {
        List<ScheduledInstallment> schedule =
                AmortisationCalculator.generate(principal, rateBp, term, FIRST_DUE);

        // The invariant the whole service rests on. "Close enough" is not a thing here.
        long principalSum = schedule.stream().mapToLong(ScheduledInstallment::principalMinor).sum();
        assertThat(principalSum).isEqualTo(principal);
    }

    @ParameterizedTest(name = "principal={0} rateBp={1} term={2}")
    @CsvSource({
            "10000000, 1200, 12",
            "10000000, 1200, 360",
            "999999,   1799, 37",
            "500000,   0,    7",
    })
    void everyInstallmentIsInternallyConsistentAndPositive(long principal, int rateBp, int term) {
        List<ScheduledInstallment> schedule =
                AmortisationCalculator.generate(principal, rateBp, term, FIRST_DUE);

        assertThat(schedule).hasSize(term);
        for (ScheduledInstallment i : schedule) {
            assertThat(i.totalMinor()).isEqualTo(i.principalMinor() + i.interestMinor());
            assertThat(i.totalMinor()).isPositive();
            assertThat(i.principalMinor()).isPositive();
            assertThat(i.interestMinor()).isNotNegative();
        }
    }

    @Test
    void sequenceNumbersAndDueDatesAreContiguousAndMonthly() {
        List<ScheduledInstallment> schedule =
                AmortisationCalculator.generate(5_000_000L, 900, 24, FIRST_DUE);

        for (int i = 0; i < schedule.size(); i++) {
            assertThat(schedule.get(i).sequenceNo()).isEqualTo(i + 1);
            assertThat(schedule.get(i).dueDate()).isEqualTo(FIRST_DUE.plusMonths(i));
        }
    }

    @Test
    void interestDeclinesAsPrincipalIsRepaid() {
        List<ScheduledInstallment> schedule =
                AmortisationCalculator.generate(10_000_000L, 1_200, 36, FIRST_DUE);

        // Reducing balance means each period's interest is charged on a smaller
        // outstanding than the last. A flat or rising series means the balance is not
        // actually reducing — the classic amortisation bug.
        for (int i = 1; i < schedule.size(); i++) {
            assertThat(schedule.get(i).interestMinor())
                    .isLessThanOrEqualTo(schedule.get(i - 1).interestMinor());
        }
    }

    @Test
    void roundingResidueLandsInTheFinalInstallmentOnly() {
        List<ScheduledInstallment> schedule =
                AmortisationCalculator.generate(999_999L, 1_799, 37, FIRST_DUE);

        // Every installment except the last carries the same total; only the final one
        // may differ, and only by the accumulated rounding residue.
        long firstTotal = schedule.getFirst().totalMinor();
        for (int i = 0; i < schedule.size() - 1; i++) {
            assertThat(schedule.get(i).totalMinor()).isEqualTo(firstTotal);
        }
        assertThat(Math.abs(schedule.getLast().totalMinor() - firstTotal))
                .isLessThan(schedule.size());
    }

    @Test
    void interestFreeLoanChargesNoInterest() {
        List<ScheduledInstallment> schedule =
                AmortisationCalculator.generate(700_000L, 0, 7, FIRST_DUE);

        assertThat(schedule).allSatisfy(i -> assertThat(i.interestMinor()).isZero());
        assertThat(schedule).allSatisfy(i -> assertThat(i.totalMinor()).isEqualTo(100_000L));
    }

    @Test
    void interestFreeLoanThatDoesNotDivideEvenlyStillSumsExactly() {
        List<ScheduledInstallment> schedule =
                AmortisationCalculator.generate(100_003L, 0, 3, FIRST_DUE);

        assertThat(schedule.stream().mapToLong(ScheduledInstallment::principalMinor).sum())
                .isEqualTo(100_003L);
    }

    @Test
    void isDeterministic() {
        // Two identical requests must produce byte-identical schedules, otherwise the
        // nightly drift detector would flag healthy loans forever.
        assertThat(AmortisationCalculator.generate(4_321_000L, 1_150, 48, FIRST_DUE))
                .isEqualTo(AmortisationCalculator.generate(4_321_000L, 1_150, 48, FIRST_DUE));
    }

    @Test
    void returnedScheduleIsImmutable() {
        List<ScheduledInstallment> schedule =
                AmortisationCalculator.generate(1_000_000L, 1_000, 6, FIRST_DUE);

        assertThatThrownBy(schedule::clear).isInstanceOf(UnsupportedOperationException.class);
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L, -10_000L})
    void rejectsNonPositivePrincipal(long principal) {
        assertThatThrownBy(() -> AmortisationCalculator.generate(principal, 1_200, 12, FIRST_DUE))
                .isInstanceOf(InvalidLoanTermsException.class)
                .hasMessageContaining("principal must be positive");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, 481, 1_000})
    void rejectsTermsOutsideTheProductRange(int term) {
        assertThatThrownBy(() -> AmortisationCalculator.generate(10_000_000L, 1_200, term, FIRST_DUE))
                .isInstanceOf(InvalidLoanTermsException.class)
                .hasMessageContaining("term must be between");
    }

    @Test
    void rejectsNegativeRate() {
        assertThatThrownBy(() -> AmortisationCalculator.generate(10_000_000L, -1, 12, FIRST_DUE))
                .isInstanceOf(InvalidLoanTermsException.class)
                .hasMessageContaining("rate must not be negative");
    }

    @Test
    void rejectsAPrincipalTooSmallToSplitAcrossTheTerm() {
        assertThatThrownBy(() -> AmortisationCalculator.generate(5L, 1_200, 12, FIRST_DUE))
                .isInstanceOf(InvalidLoanTermsException.class)
                .hasMessageContaining("too small");
    }

    @Test
    void rejectsMissingFirstDueDate() {
        assertThatThrownBy(() -> AmortisationCalculator.generate(10_000_000L, 1_200, 12, null))
                .isInstanceOf(InvalidLoanTermsException.class)
                .hasMessageContaining("first due date");
    }

    @Test
    void refusesTermsThatWouldNeverAmortise() {
        // An extreme rate makes the rounded EMI smaller than the first period's interest,
        // so the balance would grow forever. Refuse rather than issue the loan.
        assertThatThrownBy(() -> AmortisationCalculator.generate(1_000L, 100_000, 360, FIRST_DUE))
                .isInstanceOf(InvalidLoanTermsException.class);
    }
}
