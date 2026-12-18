package com.fintech.platform.identity.domain.exception;

/**
 * A rotated or revoked refresh token was presented — the signature of token theft.
 * The whole family is revoked before this is thrown.
 */
public class TokenReuseException extends IdentityDomainException {

    public TokenReuseException() {
        super("Refresh token reuse detected; session revoked");
    }
}
