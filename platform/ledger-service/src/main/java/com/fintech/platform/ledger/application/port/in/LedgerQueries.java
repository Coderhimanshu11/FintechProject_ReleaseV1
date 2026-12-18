package com.fintech.platform.ledger.application.port.in;

import com.fintech.platform.ledger.domain.model.Direction;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read side: authoritative balance, statement pages, and the reconciliation report. */
public interface LedgerQueries {

    BalanceView balance(UUID accountId);

    StatementPage statement(UUID accountId, Instant from, Instant to, int page, int size);

    ReconReport recon();
    
    AccountView account(UUID accountId);

    record AccountView(
        UUID accountId,
        String ownerRef,
        String accountNumber,
        String accountType,
        String currency,
        String status
     ) {
     }

    record BalanceView(UUID accountId, String accountNumber, long balanceMinor,
                       String currency, Instant updatedAt) {
    }

    record StatementLine(long postingId, String entryRef, String description,
                         Direction direction, long amountMinor, String currency,
                         long resultingBalanceMinor, Instant postedAt) {
    }

    record StatementPage(List<StatementLine> lines, int page, int size, long totalElements) {
    }

    record DriftRow(UUID accountId, long projectedMinor, long journalMinor) {
    }

    record ReconReport(long totalDebitsMinor, long totalCreditsMinor,
                       boolean journalBalanced, List<DriftRow> drift) {
    }
}
