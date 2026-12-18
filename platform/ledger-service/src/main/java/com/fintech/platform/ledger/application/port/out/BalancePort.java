package com.fintech.platform.ledger.application.port.out;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface BalancePort {

    /** Creates the zero-balance projection row at account creation. */
    void initializeZero(UUID accountId, Instant now);

    /**
     * Row-locks the balance projections for the given accounts. Callers must pass ids
     * in ascending order — deterministic lock ordering is the platform's deadlock
     * prevention strategy, and this contract makes it explicit.
     */
    Map<UUID, Long> lockBalancesInOrder(List<UUID> sortedAccountIds);

    void updateBalances(Map<UUID, Long> newBalancesMinor, UUID lastEntryId, Instant now);
}
