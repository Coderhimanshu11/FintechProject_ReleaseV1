package com.fintech.platform.notification.domain.service;

import com.fintech.platform.notification.domain.model.NotificationCategory;
import com.fintech.platform.notification.domain.model.SuppressionDecision;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class SuppressionPolicyTest {

    private static final ZoneId LONDON = ZoneId.of("Europe/London");
    private static final ZoneId KOLKATA = ZoneId.of("Asia/Kolkata");

    /** 2026-07-27 02:00 UTC — inside a 22:00-07:00 window for London. */
    private static final Instant NIGHT = Instant.parse("2026-07-27T02:00:00Z");
    private static final Instant MIDDAY = Instant.parse("2026-07-27T12:00:00Z");

    // --- security is absolute ---------------------------------------------------------

    @Test
    void securityNoticesAreSentEvenWhenTheRecipientOptedOut() {
        // The attacker's first move is to silence the alarm. This must be impossible.
        SuppressionDecision decision = SuppressionPolicy.evaluate(
                NotificationCategory.SECURITY, false, 22, 7, LONDON, NIGHT);

        assertThat(decision.shouldSend()).isTrue();
    }

    @Test
    void securityNoticesIgnoreQuietHours() {
        // For a fraud alert, the quiet-hours delay is the attack window.
        SuppressionDecision decision = SuppressionPolicy.evaluate(
                NotificationCategory.SECURITY, true, 0, 23, LONDON, NIGHT);

        assertThat(decision.shouldSend()).isTrue();
    }

    // --- opt-out ----------------------------------------------------------------------

    @Test
    void marketingIsSuppressedWhenDisabled() {
        SuppressionDecision decision = SuppressionPolicy.evaluate(
                NotificationCategory.MARKETING, false, null, null, LONDON, MIDDAY);

        assertThat(decision.outcome()).isEqualTo(SuppressionDecision.Outcome.SUPPRESS);
        assertThat(decision.reason()).isEqualTo("RECIPIENT_OPTED_OUT");
    }

    @Test
    void aStoredOptOutCannotSilenceACategoryThatForbidsIt() {
        // The preferences API refuses to write this, but a bad migration or a direct
        // UPDATE must not be able to disable a mandatory notice either.
        SuppressionDecision decision = SuppressionPolicy.evaluate(
                NotificationCategory.SECURITY, false, null, null, LONDON, MIDDAY);

        assertThat(decision.shouldSend()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = NotificationCategory.class, names = {"TRANSACTIONAL", "MARKETING"})
    void suppressibleCategoriesHonourTheOptOut(NotificationCategory category) {
        assertThat(SuppressionPolicy.evaluate(category, false, null, null, LONDON, MIDDAY)
                .outcome()).isEqualTo(SuppressionDecision.Outcome.SUPPRESS);
    }

    // --- quiet hours ------------------------------------------------------------------

    @Test
    void quietHoursDeferRatherThanDrop() {
        SuppressionDecision decision = SuppressionPolicy.evaluate(
                NotificationCategory.TRANSACTIONAL, true, 22, 7, LONDON, NIGHT);

        // Deferred, not suppressed: the customer still learns their loan was approved,
        // just not at 3 a.m. Recording it as suppressed would tell an auditor they were
        // never informed at all.
        assertThat(decision.outcome()).isEqualTo(SuppressionDecision.Outcome.DEFER);
        assertThat(decision.reason()).isEqualTo("QUIET_HOURS");
    }

    @Test
    void sendsOutsideTheQuietWindow() {
        assertThat(SuppressionPolicy.evaluate(
                NotificationCategory.TRANSACTIONAL, true, 22, 7, LONDON, MIDDAY)
                .shouldSend()).isTrue();
    }

    @ParameterizedTest(name = "window {0}-{1}, hour {2} -> quiet={3}")
    @CsvSource({
            // Crosses midnight — the case a naive start<=h<end check gets wrong always.
            "22, 7, 23, true",
            "22, 7,  2, true",
            "22, 7,  6, true",
            "22, 7,  7, false",   // end is exclusive
            "22, 7, 21, false",
            "22, 7, 22, true",    // start is inclusive
            // Same-day window.
            " 9, 17, 12, true",
            " 9, 17,  8, false",
            " 9, 17, 17, false",
            " 9, 17,  9, true",
    })
    void handlesWindowsThatCrossMidnight(int start, int end, int hourUtc, boolean expectedQuiet) {
        Instant at = Instant.parse(String.format("2026-07-27T%02d:00:00Z", hourUtc));

        assertThat(SuppressionPolicy.inQuietHours(start, end, ZoneId.of("UTC"), at))
                .isEqualTo(expectedQuiet);
    }

    @Test
    void anEmptyWindowIsNotATwentyFourHourWindow() {
        // start == end must mean "no quiet hours", not "always quiet". Reading it the
        // other way silently stops every non-security message for that recipient.
        assertThat(SuppressionPolicy.inQuietHours(3, 3, ZoneId.of("UTC"), NIGHT)).isFalse();
    }

    @Test
    void quietHoursAreEvaluatedInTheRecipientsTimezone() {
        // 02:00 UTC is 07:30 in Kolkata — outside a 22:00-07:00 window there, inside it
        // in London. Evaluating in server time would wake half the customer base.
        assertThat(SuppressionPolicy.inQuietHours(22, 7, LONDON, NIGHT)).isTrue();
        assertThat(SuppressionPolicy.inQuietHours(22, 7, KOLKATA, NIGHT)).isFalse();
    }

    @Test
    void missingQuietHoursMeansNoQuietHours() {
        assertThat(SuppressionPolicy.inQuietHours(null, 7, LONDON, NIGHT)).isFalse();
        assertThat(SuppressionPolicy.inQuietHours(22, null, LONDON, NIGHT)).isFalse();
        assertThat(SuppressionPolicy.inQuietHours(22, 7, null, NIGHT)).isFalse();
    }

    // --- rescheduling -----------------------------------------------------------------

    @Test
    void deferredMessagesAreRescheduledToTheEndOfTheWindow() {
        Instant next = SuppressionPolicy.nextSendableAt(7, ZoneId.of("UTC"), NIGHT);

        assertThat(next).isEqualTo(Instant.parse("2026-07-27T07:00:00Z"));
    }

    @Test
    void reschedulingRollsToTomorrowWhenTheWindowEndHasPassed() {
        Instant next = SuppressionPolicy.nextSendableAt(7, ZoneId.of("UTC"), MIDDAY);

        assertThat(next).isEqualTo(Instant.parse("2026-07-28T07:00:00Z"));
    }

    @Test
    void reschedulingIsDstCorrect() {
        // 2026-03-29 is the spring-forward date in Europe/London: 01:00 GMT becomes
        // 02:00 BST. Naive "add N hours" arithmetic is an hour wrong across this
        // boundary; the zoned conversion is not.
        Instant beforeSpringForward = Instant.parse("2026-03-29T00:30:00Z");
        Instant next = SuppressionPolicy.nextSendableAt(7, LONDON, beforeSpringForward);

        // 07:00 BST == 06:00 UTC.
        assertThat(next).isEqualTo(Instant.parse("2026-03-29T06:00:00Z"));
    }

    @Test
    void noQuietHoursMeansSendableNow() {
        assertThat(SuppressionPolicy.nextSendableAt(null, LONDON, NIGHT)).isEqualTo(NIGHT);
    }
}
