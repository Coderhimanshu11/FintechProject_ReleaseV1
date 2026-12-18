package com.fintech.platform.ledger.application.port.in;

import com.fintech.platform.ledger.domain.model.AccountType;
import com.fintech.platform.ledger.domain.model.LedgerAccount;

public interface CreateAccountUseCase {

    LedgerAccount create(CreateAccountCommand command);

    record CreateAccountCommand(
            String ownerRef,
            AccountType type,
            String currency,
            boolean allowNegative
    ) {
    }
}
