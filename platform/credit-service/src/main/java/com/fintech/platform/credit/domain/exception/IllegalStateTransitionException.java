package com.fintech.platform.credit.domain.exception;

/**
 * An operation was attempted against an aggregate in the wrong state — approving an
 * already-rejected application, disbursing twice. Always a 409, never a retry: the
 * request is not going to become valid by repeating it.
 */
public class IllegalStateTransitionException extends CreditDomainException {

    public IllegalStateTransitionException(String aggregate, Object from, Object to) {
        super(aggregate + " cannot move from " + from + " to " + to);
    }
}
