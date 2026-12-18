package com.fintech.platform.ledger.application.service;

import com.fintech.platform.ledger.application.port.in.LedgerQueries;
import com.fintech.platform.ledger.application.port.out.AccountPort;
import com.fintech.platform.ledger.application.port.out.QueryPort;
import com.fintech.platform.ledger.domain.exception.AccountNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class LedgerQueryService implements LedgerQueries {

    private final QueryPort queryPort;
    private final AccountPort accountPort;

    public LedgerQueryService(QueryPort queryPort, AccountPort accountPort) {
        this.queryPort = queryPort;
        this.accountPort=accountPort;
    }

    @Override
    public BalanceView balance(UUID accountId) {
        return queryPort.balance(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId.toString()));
    }

    @Override
    public StatementPage statement(UUID accountId, Instant from, Instant to, int page, int size) {
        return queryPort.statement(accountId, from, to, page, size);
    }

    @Override
    public ReconReport recon() {
        return queryPort.recon();
    }

    @Override
    public AccountView account(UUID accountId) {
        var account = accountPort.findById(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId.toString()));

        return new AccountView(
                account.id(),
                account.ownerRef(),
                account.accountNumber(),
                account.type().name(),
                account.currency().getCurrencyCode(),
                account.status().name()
        );
    }
}
