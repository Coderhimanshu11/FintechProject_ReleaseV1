package com.fintech.platform.credit.domain.service;

import com.fintech.platform.credit.domain.exception.InvalidLoanTermsException;
import com.fintech.platform.credit.domain.model.ScheduledInstallment;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Generates a reducing-balance amortisation schedule.
 *
 * <p>This class is the reason credit-service can be trusted with money. Two properties
 * are guaranteed by construction and asserted before any schedule is returned:
 *
 * <ul>
 *   <li>the principal components sum to <em>exactly</em> the disbursed principal — not
 *       "to within a cent", exactly; and</li>
 *   <li>every installment's total equals its principal plus its interest.</li>
 * </ul>
 *
 * <p>Rounding residue is unavoidable: an EMI rounded to whole minor units almost never
 * divides a principal evenly. The residue is pushed into the <em>final</em> installment
 * rather than smeared across the schedule, because a customer can be shown one final
 * installment that differs by a few cents, but cannot be shown a schedule whose numbers
 * do not add up.
 *
 * <p>Pure domain logic: no clock, no database, no Spring. The disbursement date is an
 * argument, never {@code LocalDate.now()}.
 */
public final class AmortisationCalculator {

    /** Basis points per whole unit: 10 000 bp = 100%. */
    private static final BigDecimal BASIS_POINTS = BigDecimal.valueOf(10_000L);
    private static final BigDecimal MONTHS_PER_YEAR = BigDecimal.valueOf(12L);

    /**
     * 34 digits: enough that {@code (1+r)^n} for a 30-year loan carries no meaningful
     * error, while still being a bounded, deterministic precision. Unlimited precision
     * would risk a non-terminating decimal expansion throwing at runtime.
     */
    private static final MathContext PRECISION = new MathContext(34, RoundingMode.HALF_EVEN);

    /** Loans longer than this are not a product; the bound also caps {@code pow()} cost. */
    private static final int MAX_TERM_MONTHS = 480;

    private AmortisationCalculator() {
    }

    /**
     * @param principalMinor total advanced to the customer, in minor units
     * @param annualRateBp   nominal annual rate in basis points (integer by design —
     *                       a {@code double} rate reintroduces exactly the error the
     *                       minor-unit discipline exists to prevent)
     * @param termMonths     number of installments
     * @param firstDueDate   due date of installment 1; subsequent ones fall monthly
     */
    public static List<ScheduledInstallment> generate(long principalMinor, int annualRateBp,
                                                      int termMonths, LocalDate firstDueDate) {
        validate(principalMinor, annualRateBp, termMonths, firstDueDate);

        BigDecimal monthlyRate = monthlyRate(annualRateBp);
        long emiMinor = monthlyPayment(principalMinor, monthlyRate, termMonths);

        List<ScheduledInstallment> schedule = new ArrayList<>(termMonths);
        long outstanding = principalMinor;

        for (int sequence = 1; sequence <= termMonths; sequence++) {
            boolean last = sequence == termMonths;

            long interest = interestOn(outstanding, monthlyRate);
            long principal;
            if (last) {
                // The final installment clears whatever remains. This is what makes the
                // principal sum exact instead of approximately right.
                principal = outstanding;
            } else {
                principal = emiMinor - interest;
                // Defensive: an EMI that does not cover its own interest means the
                // balance grows forever. Catch it here rather than discovering it as a
                // negative-amortisation loan in production.
                if (principal <= 0) {
                    throw new InvalidLoanTermsException(
                            "EMI " + emiMinor + " does not cover interest " + interest
                                    + " at installment " + sequence + "; loan would never amortise");
                }
                principal = Math.min(principal, outstanding);
            }

            schedule.add(new ScheduledInstallment(sequence, firstDueDate.plusMonths(sequence - 1L),
                    principal, interest, principal + interest));
            outstanding -= principal;
        }

        assertInvariants(schedule, principalMinor, outstanding);
        return List.copyOf(schedule);
    }

    /**
     * Equated monthly installment, reducing balance:
     * {@code E = P·r·(1+r)^n / ((1+r)^n − 1)}.
     */
    public static long monthlyPayment(long principalMinor, BigDecimal monthlyRate, int termMonths) {
        if (monthlyRate.signum() == 0) {
            // Interest-free: the closed form divides by zero. Rounded up so the schedule
            // never finishes owing money; the final installment absorbs the difference.
            return ceilDiv(principalMinor, termMonths);
        }
        BigDecimal onePlusR = BigDecimal.ONE.add(monthlyRate);
        BigDecimal compounded = onePlusR.pow(termMonths, PRECISION);
        BigDecimal numerator = BigDecimal.valueOf(principalMinor)
                .multiply(monthlyRate, PRECISION)
                .multiply(compounded, PRECISION);
        BigDecimal denominator = compounded.subtract(BigDecimal.ONE);
        return numerator.divide(denominator, PRECISION)
                .setScale(0, RoundingMode.HALF_EVEN)
                .longValueExact();
    }

    /** Nominal annual rate in basis points to a periodic monthly rate. */
    public static BigDecimal monthlyRate(int annualRateBp) {
        return BigDecimal.valueOf(annualRateBp)
                .divide(BASIS_POINTS, PRECISION)
                .divide(MONTHS_PER_YEAR, PRECISION);
    }

    /**
     * HALF_EVEN, not HALF_UP. Over a long schedule HALF_UP rounds in the bank's favour
     * on every tie; HALF_EVEN does not accumulate a bias. Regulators care about this.
     */
    private static long interestOn(long outstandingMinor, BigDecimal monthlyRate) {
        return BigDecimal.valueOf(outstandingMinor)
                .multiply(monthlyRate, PRECISION)
                .setScale(0, RoundingMode.HALF_EVEN)
                .longValueExact();
    }

    private static long ceilDiv(long value, int divisor) {
        return -Math.floorDiv(-value, divisor);
    }

    private static void validate(long principalMinor, int annualRateBp, int termMonths,
                                 LocalDate firstDueDate) {
        if (principalMinor <= 0) {
            throw new InvalidLoanTermsException("principal must be positive, was " + principalMinor);
        }
        if (annualRateBp < 0) {
            throw new InvalidLoanTermsException("rate must not be negative, was " + annualRateBp);
        }
        if (termMonths <= 0 || termMonths > MAX_TERM_MONTHS) {
            throw new InvalidLoanTermsException(
                    "term must be between 1 and " + MAX_TERM_MONTHS + " months, was " + termMonths);
        }
        if (firstDueDate == null) {
            throw new InvalidLoanTermsException("first due date is required");
        }
        if (principalMinor < termMonths) {
            // Fewer minor units than installments means at least one installment would
            // be zero, which is not a loan.
            throw new InvalidLoanTermsException(
                    "principal " + principalMinor + " is too small for " + termMonths + " installments");
        }
    }

    /**
     * Belt and braces. If these ever fail the bug is in this class, and the correct
     * outcome is a refused disbursement rather than a wrong schedule reaching a customer.
     */
    private static void assertInvariants(List<ScheduledInstallment> schedule,
                                         long principalMinor, long outstanding) {
        if (outstanding != 0L) {
            throw new IllegalStateException(
                    "schedule leaves " + outstanding + " minor units outstanding");
        }
        long principalSum = 0L;
        for (ScheduledInstallment installment : schedule) {
            if (installment.totalMinor() != installment.principalMinor() + installment.interestMinor()) {
                throw new IllegalStateException(
                        "installment " + installment.sequenceNo() + " total does not equal its parts");
            }
            if (installment.totalMinor() <= 0L) {
                throw new IllegalStateException(
                        "installment " + installment.sequenceNo() + " is not positive");
            }
            principalSum = Math.addExact(principalSum, installment.principalMinor());
        }
        if (principalSum != principalMinor) {
            throw new IllegalStateException(
                    "principal components sum to " + principalSum + ", expected " + principalMinor);
        }
    }
}
