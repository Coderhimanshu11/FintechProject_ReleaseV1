package com.fintech.platform.ledger.domain.model;

/**
 * Posting direction. Balance convention: accounts are carried from the customer-liability
 * perspective — a CREDIT increases the balance, a DEBIT decreases it. The sign lives
 * here, never in the amount (amounts are always positive).
 */
public enum Direction {
    DEBIT('D', -1),
    CREDIT('C', +1);

    private final char code;
    private final int sign;

    Direction(char code, int sign) {
        this.code = code;
        this.sign = sign;
    }

    public char code() {
        return code;
    }

    public int sign() {
        return sign;
    }

    public static Direction fromCode(char code) {
        return switch (code) {
            case 'D' -> DEBIT;
            case 'C' -> CREDIT;
            default -> throw new IllegalArgumentException("Unknown direction code: " + code);
        };
    }
}
