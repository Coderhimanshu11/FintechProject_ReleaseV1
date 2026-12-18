package com.fintech.platform.intelligence.application.service;

import com.fintech.platform.intelligence.application.port.in.InsightQueries;
import com.fintech.platform.intelligence.application.port.out.FeatureStorePort;
import com.fintech.platform.intelligence.domain.model.AccountFeatures;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Read-side projections over the same feature store the rules use — CQRS in its
 * narrow, justified form: one write path (events), two very different readers.
 */
@Service
public class InsightService implements InsightQueries {

    private final FeatureStorePort features;
    private final Clock clock;

    public InsightService(FeatureStorePort features, Clock clock) {
        this.features = features;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public AccountInsights forAccount(UUID accountId) {
        AccountFeatures f = features.load(accountId, null, clock.instant());
        return new AccountInsights(accountId, f.paymentsLastHour(), f.amountLastHourMinor(),
                f.paymentsLastDay(), f.amountLastDayMinor(), f.lifetimePayments(),
                f.maxPaymentMinor(), f.updatedAt(), observations(f));
    }

    private List<String> observations(AccountFeatures f) {
        List<String> observations = new ArrayList<>();
        if (f.isNewAccount()) {
            observations.add("No payment history yet — activity will appear here after your "
                    + "first payment.");
            return observations;
        }
        observations.add("You have made %d payment(s) in the last 24 hours totalling %s."
                .formatted(f.paymentsLastDay(), formatMinor(f.amountLastDayMinor())));
        if (f.paymentsLastHour() >= 3) {
            observations.add("Unusually busy hour: %d payments in the last 60 minutes."
                    .formatted(f.paymentsLastHour()));
        }
        observations.add("Your largest single payment so far is %s."
                .formatted(formatMinor(f.maxPaymentMinor())));
        return observations;
    }

    private static String formatMinor(long minor) {
        return "%d.%02d".formatted(minor / 100, Math.abs(minor % 100));
    }
}
