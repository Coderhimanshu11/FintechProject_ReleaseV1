package com.fintech.platform.ledger.application.port.in;


import com.fintech.platform.ledger.domain.model.LedgerAccount;

import java.util.UUID;

public interface ProvisionPrimaryAccountUseCase {

    LedgerAccount provision(ProvisionPrimaryAccountCommand command);

    record ProvisionPrimaryAccountCommand(
            UUID customerId,
            String currency
    ) {
    }
}