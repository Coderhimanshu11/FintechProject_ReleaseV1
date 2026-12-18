package com.fintech.platform.ledger.domain.service;

import com.fintech.platform.ledger.domain.exception.UnbalancedEntryException;
import com.fintech.platform.ledger.domain.model.Direction;
import com.fintech.platform.ledger.domain.model.Posting;

import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The double-entry invariant: a posting set is acceptable only if, for every currency
 * it touches, total debits equal total credits. This is the one rule that makes the
 * ledger a ledger; it runs before any I/O.
 */
public final class EntryValidator {

    private static final int MIN_POSTINGS = 2;

    public void validate(List<Posting> postings) {
        if (postings == null || postings.size() < MIN_POSTINGS) {
            throw new UnbalancedEntryException(
                    "An entry requires at least %d postings".formatted(MIN_POSTINGS));
        }
        Map<Currency, Long> netByCurrency = new HashMap<>();
        for (Posting posting : postings) {
            long signed = posting.direction() == Direction.DEBIT
                    ? posting.amount().minorUnits()
                    : -posting.amount().minorUnits();
            netByCurrency.merge(posting.amount().currency(), signed, Math::addExact);
        }
        netByCurrency.forEach((currency, net) -> {
            if (net != 0L) {
                throw new UnbalancedEntryException(
                        "Debits and credits differ by %d minor units in %s"
                                .formatted(net, currency.getCurrencyCode()));
            }
        });
    }
}
