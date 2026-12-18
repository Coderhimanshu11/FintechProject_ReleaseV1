package com.fintech.platform.credit.domain.exception;

import java.util.UUID;

public class ApplicationNotFoundException extends CreditDomainException {

    public ApplicationNotFoundException(UUID applicationId) {
        super("loan application not found: " + applicationId);
    }
}
