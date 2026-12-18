package com.fintech.platform.intelligence.application.port.in;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface InsightQueries {

    AccountInsights forAccount(UUID accountId);

    record AccountInsights(UUID accountId, int paymentsLastHour, long amountLastHourMinor,
                           int paymentsLastDay, long amountLastDayMinor,
                           long lifetimePayments, long maxPaymentMinor,
                           Instant featuresUpdatedAt, List<String> observations) {
    }
}
