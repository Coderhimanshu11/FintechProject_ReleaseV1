package com.fintech.platform.ledger.application.service;

import com.fintech.platform.commons.id.Uuids;
import com.fintech.platform.ledger.application.port.in.CreateAccountUseCase;
import com.fintech.platform.ledger.application.port.out.AccountPort;
import com.fintech.platform.ledger.application.port.out.BalancePort;
import com.fintech.platform.ledger.domain.model.AccountStatus;
import com.fintech.platform.ledger.domain.model.LedgerAccount;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Currency;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class CreateAccountService implements CreateAccountUseCase {

    private static final int MAX_NUMBER_ATTEMPTS = 5;

    private final AccountPort accountPort;
    private final BalancePort balancePort;
    private final Clock clock;

    public CreateAccountService(AccountPort accountPort, BalancePort balancePort, Clock clock) {
        this.accountPort = accountPort;
        this.balancePort = balancePort;
        this.clock = clock;
    }

    @Override
    @Transactional
    public LedgerAccount create(CreateAccountCommand command) {
        Instant now = clock.instant();
        LedgerAccount account = new LedgerAccount(
                Uuids.v7(),
                generateAccountNumber(),
                command.ownerRef(),
                command.type(),
                Currency.getInstance(command.currency()),
                AccountStatus.ACTIVE,
                command.allowNegative(),
                now);
        accountPort.save(account);
        balancePort.initializeZero(account.id(), now);
        return account;
    }

    private String generateAccountNumber() {
        for (int attempt = 0; attempt < MAX_NUMBER_ATTEMPTS; attempt++) {
            String candidate = "LA%016d".formatted(
                    ThreadLocalRandom.current().nextLong(10_000_000_000_000_000L));
            if (!accountPort.accountNumberExists(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Unable to allocate a unique account number");
    }
}
