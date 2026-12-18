package com.fintech.platform.commons.money;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Currency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final Currency EUR = Currency.getInstance("EUR");

    @Nested
    class Construction {

        @Test
        void decimalRoundTripsThroughMinorUnits() {
            Money money = Money.of(new BigDecimal("123.45"), USD);
            assertThat(money.minorUnits()).isEqualTo(12345L);
            assertThat(money.toDecimal()).isEqualByComparingTo("123.45");
        }

        @Test
        void rejectsSubMinorUnitPrecision() {
            assertThatThrownBy(() -> Money.of(new BigDecimal("1.005"), USD))
                    .isInstanceOf(ArithmeticException.class);
        }

        @Test
        void rejectsNullCurrency() {
            assertThatThrownBy(() -> Money.ofMinor(1L, null))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    @Nested
    class Arithmetic {

        @Test
        void addsAndSubtractsExactly() {
            Money a = Money.of(new BigDecimal("0.10"), USD);
            Money b = Money.of(new BigDecimal("0.20"), USD);
            assertThat(a.plus(b).toDecimal()).isEqualByComparingTo("0.30");
            assertThat(b.minus(a).toDecimal()).isEqualByComparingTo("0.10");
        }

        @Test
        void refusesCrossCurrencyArithmetic() {
            Money dollars = Money.ofMinor(100, USD);
            Money euros = Money.ofMinor(100, EUR);
            assertThatThrownBy(() -> dollars.plus(euros))
                    .isInstanceOf(CurrencyMismatchException.class)
                    .hasMessageContaining("USD")
                    .hasMessageContaining("EUR");
        }

        @Test
        void overflowThrowsInsteadOfWrapping() {
            Money max = Money.ofMinor(Long.MAX_VALUE, USD);
            Money one = Money.ofMinor(1, USD);
            assertThatThrownBy(() -> max.plus(one)).isInstanceOf(ArithmeticException.class);
        }

        @Test
        void signPredicates() {
            assertThat(Money.ofMinor(-1, USD).isNegative()).isTrue();
            assertThat(Money.ofMinor(1, USD).isPositive()).isTrue();
            assertThat(Money.zero(USD).isZero()).isTrue();
        }
    }

    @Test
    void comparesWithinCurrencyOnly() {
        assertThat(Money.ofMinor(200, USD)).isGreaterThan(Money.ofMinor(100, USD));
        assertThatThrownBy(() -> Money.ofMinor(1, USD).compareTo(Money.ofMinor(1, EUR)))
                .isInstanceOf(CurrencyMismatchException.class);
    }

    @Test
    void rendersHumanReadableString() {
        assertThat(Money.of(new BigDecimal("99.90"), USD)).hasToString("99.90 USD");
    }
}
