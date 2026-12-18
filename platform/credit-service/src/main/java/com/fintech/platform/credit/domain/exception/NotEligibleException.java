package com.fintech.platform.credit.domain.exception;

/** Underwriting declined. Carries the reason code, because the customer is owed one. */
public class NotEligibleException extends CreditDomainException {

    private final String reasonCode;

    public NotEligibleException(String reasonCode, String reason) {
        super(reason);
        this.reasonCode = reasonCode;
    }

    public String reasonCode() {
        return reasonCode;
    }
}
