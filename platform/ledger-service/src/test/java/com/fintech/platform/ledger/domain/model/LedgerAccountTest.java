package com.fintech.platform.ledger.domain.model;

import com.fintech.platform.commons.money.Money;
import com.fintech.platform.ledger.domain.exception.AccountNotPostableException;
import com.fintech.platform.ledger.domain.exception.LedgerDomainException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Currency;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LedgerAccountTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final Currency EUR = Currency.getInstance("EUR");

    private static LedgerAccount account(AccountStatus status) {
        return new LedgerAccount(UUID.randomUUID(), "LA0000000000000001", "cust-1",
                AccountType.LIABILITY, USD, status, false, Instant.now());
    }

    @Test
    void activeAccountAcceptsMatchingCurrency() {
        assertThatCode(() -> account(AccountStatus.ACTIVE).ensurePostable(USD))
                .doesNotThrowAnyException();
    }

    @Test
    void frozenAndClosedAccountsRejectPostings() {
        assertThatThrownBy(() -> account(AccountStatus.FROZEN).ensurePostable(USD))
                .isInstanceOf(AccountNotPostableException.class);
        assertThatThrownBy(() -> account(AccountStatus.CLOSED).ensurePostable(USD))
                .isInstanceOf(AccountNotPostableException.class);
    }

    @Test
    void currencyMismatchIsRejected() {
        assertThatThrownBy(() -> account(AccountStatus.ACTIVE).ensurePostable(EUR))
                .isInstanceOf(AccountNotPostableException.class)
                .hasMessageContaining("EUR");
    }

    @Test
    void postingRequiresPositiveAmount() {
        assertThatThrownBy(() -> new Posting(UUID.randomUUID(), Direction.DEBIT,
                Money.ofMinor(0, USD)))
                .isInstanceOf(LedgerDomainException.class);
    }

    @Test
    void signedMinorUnitsFollowsCreditIncreasesConvention() {
        Posting debit = new Posting(UUID.randomUUID(), Direction.DEBIT, Money.ofMinor(500, USD));
        Posting credit = new Posting(UUID.randomUUID(), Direction.CREDIT, Money.ofMinor(500, USD));
        assertThat(debit.signedMinorUnits()).isEqualTo(-500);
        assertThat(credit.signedMinorUnits()).isEqualTo(500);
    }
}
