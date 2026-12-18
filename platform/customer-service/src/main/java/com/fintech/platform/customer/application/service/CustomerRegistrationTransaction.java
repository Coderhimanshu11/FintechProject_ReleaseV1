package com.fintech.platform.customer.application.service;

import com.fintech.platform.commons.id.Uuids;
import com.fintech.platform.customer.application.event.CustomerEvents;
import com.fintech.platform.customer.application.port.in.CustomerUseCases.CustomerView;
import com.fintech.platform.customer.application.port.in.CustomerUseCases.RegisterCustomerCommand;
import com.fintech.platform.customer.application.port.out.CustomerStorePort;
import com.fintech.platform.customer.application.port.out.CustomerStorePort.NewCustomer;
import com.fintech.platform.outbox.OutboxAppender;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

/**
 * The atomic half of registration: insert the customer and queue its event in one
 * transaction.
 *
 * <p>Kept in its own bean so the duplicate-key recovery read happens <em>outside</em>
 * this transaction. A failed flush marks the transaction rollback-only, and Postgres
 * refuses every subsequent statement on that connection
 * ({@code 25P02: current transaction is aborted}) — so recovering inside the same
 * transaction would turn a benign retry into a 500.
 */
@Component
class CustomerRegistrationTransaction {

    private final CustomerStorePort store;
    private final OutboxAppender outbox;
    private final Clock clock;

    CustomerRegistrationTransaction(CustomerStorePort store, OutboxAppender outbox, Clock clock) {
        this.store = store;
        this.outbox = outbox;
        this.clock = clock;
    }

    @Transactional
    CustomerView createNew(RegisterCustomerCommand command) {
        Instant now = clock.instant();
        CustomerView created = store.insert(new NewCustomer(Uuids.v7(), command.userId(),
                command.fullName(), command.dateOfBirth(), command.phone(),
                command.addressLine(), command.city(), command.postalCode(),
                command.countryCode().toUpperCase(), command.monthlyIncomeMinor(), now));
        outbox.append(created.id().toString(), CustomerEvents.REGISTERED_TYPE,
                CustomerEvents.VERSION,
                new CustomerEvents.CustomerRegistered(created.id(), created.userId(),
                        created.countryCode(), now));
        return created;
    }
}
