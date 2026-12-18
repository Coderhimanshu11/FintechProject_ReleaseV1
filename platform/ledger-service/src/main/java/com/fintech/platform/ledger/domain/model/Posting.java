package com.fintech.platform.ledger.domain.model;

import com.fintech.platform.commons.money.Money;
import com.fintech.platform.ledger.domain.exception.LedgerDomainException;

import java.util.Objects;
import java.util.UUID;

/** One leg of a journal entry. Amounts are strictly positive; the sign is the direction. */
public record Posting(UUID accountId, Direction direction, Money amount) {

    public Posting {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(amount, "amount");
        if (!amount.isPositive()) {
            throw new LedgerDomainException("Posting amount must be positive, got " + amount);
        }
    }

    /** Balance delta in minor units under the credit-increases convention. */
    public long signedMinorUnits() {
        return direction.sign() * amount.minorUnits();
    }
}
