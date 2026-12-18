package com.fintech.platform.identity.domain.exception;

public class UserAlreadyExistsException extends IdentityDomainException {

    public UserAlreadyExistsException(String detail) {
        super(detail);
    }
}
