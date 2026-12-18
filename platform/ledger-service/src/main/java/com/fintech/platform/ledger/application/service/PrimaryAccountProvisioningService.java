package com.fintech.platform.ledger.application.service;


import com.fintech.platform.ledger.application.port.in.CreateAccountUseCase;
import com.fintech.platform.ledger.application.port.in.ProvisionPrimaryAccountUseCase;
import com.fintech.platform.ledger.application.port.out.AccountPort;
import com.fintech.platform.ledger.application.port.out.AccountProvisioningPort;
import com.fintech.platform.ledger.domain.model.AccountType;
import com.fintech.platform.ledger.domain.model.LedgerAccount;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

@Service
public class PrimaryAccountProvisioningService
        implements ProvisionPrimaryAccountUseCase {

    private static final String PRODUCT_CODE = "PRIMARY_DEPOSIT";

    private final AccountProvisioningPort provisioningPort;
    private final AccountPort accountPort;
    private final CreateAccountUseCase createAccountUseCase;
    private final Clock clock;

    public PrimaryAccountProvisioningService(
            AccountProvisioningPort provisioningPort,
            AccountPort accountPort,
            CreateAccountUseCase createAccountUseCase,
            Clock clock) {

        this.provisioningPort = provisioningPort;
        this.accountPort = accountPort;
        this.createAccountUseCase = createAccountUseCase;
        this.clock = clock;
    }

    @Override
    @Transactional
    public LedgerAccount provision(ProvisionPrimaryAccountCommand command) {

        UUID customerId = command.customerId();

        String provisioningKey =
                "customer:" + customerId + ":" + PRODUCT_CODE;

        // Step 1: Reserve the provisioning key.
        boolean reserved = provisioningPort.reserveIfAbsent(
                provisioningKey,
                customerId,
                PRODUCT_CODE,
                clock.instant()
        );

        // Step 2: Reservation already exists.
        // Return the existing account instead of creating a duplicate.
        if (!reserved) {

            AccountProvisioningPort.ProvisioningRecord existing =
                    provisioningPort.findByCustomerIdAndProductCode(
                            customerId,
                            PRODUCT_CODE
                    ).orElseThrow(() -> new IllegalStateException(
                            "Provisioning reservation exists but could not be found: "
                                    + provisioningKey
                    ));

            if (!provisioningKey.equals(existing.provisioningKey())) {
                throw new IllegalStateException(
                        "Provisioning key mismatch for customer: " + customerId
                );
            }

            if (existing.accountId() == null) {
                throw new IllegalStateException(
                        "Provisioning reservation has no assigned account: "
                                + provisioningKey
                );
            }

            return accountPort.findById(existing.accountId())
                    .orElseThrow(() -> new IllegalStateException(
                            "Provisioned account does not exist: "
                                    + existing.accountId()
                    ));
        }

        // Step 3: Create the primary deposit account.
        LedgerAccount account = createAccountUseCase.create(
                new CreateAccountUseCase.CreateAccountCommand(
                        customerId.toString(),
                        AccountType.LIABILITY,
                        command.currency(),
                        false
                )
        );

        // Step 4: Assign the generated account ID to the reservation.
        provisioningPort.assignAccount(
                provisioningKey,
                account.id()
        );

        return account;
    }
}