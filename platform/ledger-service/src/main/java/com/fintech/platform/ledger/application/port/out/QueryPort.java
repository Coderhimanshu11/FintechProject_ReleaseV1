package com.fintech.platform.ledger.application.port.out;

import com.fintech.platform.ledger.application.port.in.LedgerQueries.BalanceView;
import com.fintech.platform.ledger.application.port.in.LedgerQueries.ReconReport;
import com.fintech.platform.ledger.application.port.in.LedgerQueries.StatementPage;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface QueryPort {

    Optional<BalanceView> balance(UUID accountId);

    StatementPage statement(UUID accountId, Instant from, Instant to, int page, int size);

    ReconReport recon();
}
