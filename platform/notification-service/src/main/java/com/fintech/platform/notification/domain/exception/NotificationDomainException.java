package com.fintech.platform.notification.domain.exception;

/** Base type for every business-rule violation in this service. */
public abstract class NotificationDomainException extends RuntimeException {

    protected NotificationDomainException(String message) {
        super(message);
    }
}
