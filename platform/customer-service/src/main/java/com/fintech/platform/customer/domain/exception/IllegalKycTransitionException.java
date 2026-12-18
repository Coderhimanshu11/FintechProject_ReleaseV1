package com.fintech.platform.customer.domain.exception;

import com.fintech.platform.customer.domain.model.KycStatus;

public class IllegalKycTransitionException extends CustomerDomainException {

    public IllegalKycTransitionException(KycStatus from, KycStatus to) {
        super("Illegal KYC transition %s -> %s".formatted(from, to));
    }
}
