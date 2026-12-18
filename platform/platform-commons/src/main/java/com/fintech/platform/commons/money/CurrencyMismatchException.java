package com.fintech.platform.commons.money;

import java.util.Currency;

/** Thrown when arithmetic is attempted across two different currencies. */
public class CurrencyMismatchException extends IllegalArgumentException {

    public CurrencyMismatchException(Currency left, Currency right) {
        super("Currency mismatch: %s vs %s".formatted(left.getCurrencyCode(), right.getCurrencyCode()));
    }
}
