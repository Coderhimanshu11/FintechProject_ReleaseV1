package com.fintech.platform.ledger.domain.service;

import com.fintech.platform.commons.money.Money;
import com.fintech.platform.ledger.domain.exception.UnbalancedEntryException;
import com.fintech.platform.ledger.domain.model.Direction;
import com.fintech.platform.ledger.domain.model.Posting;
import org.junit.jupiter.api.Test;

import java.util.Currency;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EntryValidatorTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final Currency EUR = Currency.getInstance("EUR");

    private final EntryValidator validator = new EntryValidator();

    private static Posting posting(Direction direction, long minor, Currency currency) {
        return new Posting(UUID.randomUUID(), direction, Money.ofMinor(minor, currency));
    }

    @Test
    void acceptsBalancedPair() {
        assertThatCode(() -> validator.validate(List.of(
                posting(Direction.DEBIT, 100_00, USD),
                posting(Direction.CREDIT, 100_00, USD))))
                .doesNotThrowAnyException();
    }

    @Test
    void acceptsMultiLegAndMultiCurrencyWhenEachCurrencyBalances() {
        assertThatCode(() -> validator.validate(List.of(
                posting(Direction.DEBIT, 100_00, USD),
                posting(Direction.CREDIT, 60_00, USD),
                posting(Direction.CREDIT, 40_00, USD),
                posting(Direction.DEBIT, 5_00, EUR),
                posting(Direction.CREDIT, 5_00, EUR))))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsUnbalancedSet() {
        assertThatThrownBy(() -> validator.validate(List.of(
                posting(Direction.DEBIT, 100_00, USD),
                posting(Direction.CREDIT, 99_99, USD))))
                .isInstanceOf(UnbalancedEntryException.class)
                .hasMessageContaining("USD");
    }

    @Test
    void rejectsCurrencyBalancedOnlyInAggregate() {
        // 100 USD debit vs 100 EUR credit nets to zero only if you ignore currency.
        assertThatThrownBy(() -> validator.validate(List.of(
                posting(Direction.DEBIT, 100_00, USD),
                posting(Direction.CREDIT, 100_00, EUR))))
                .isInstanceOf(UnbalancedEntryException.class);
    }

    @Test
    void rejectsFewerThanTwoPostings() {
        assertThatThrownBy(() -> validator.validate(List.of(
                posting(Direction.DEBIT, 100_00, USD))))
                .isInstanceOf(UnbalancedEntryException.class);
    }

    @Test
    void rejectsNullAndEmpty() {
        assertThatThrownBy(() -> validator.validate(null))
                .isInstanceOf(UnbalancedEntryException.class);
        assertThatThrownBy(() -> validator.validate(List.of()))
                .isInstanceOf(UnbalancedEntryException.class);
    }
}
