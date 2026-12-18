package com.fintech.platform.identity.domain.exception;

/** Uniform failure for unknown user / bad password / bad code — no user enumeration. */
public class InvalidCredentialsException extends IdentityDomainException {

    public InvalidCredentialsException() {
        super("Invalid credentials");
    }
}
