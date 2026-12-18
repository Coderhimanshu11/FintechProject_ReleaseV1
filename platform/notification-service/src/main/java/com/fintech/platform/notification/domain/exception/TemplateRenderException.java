package com.fintech.platform.notification.domain.exception;

/** A template could not be rendered. Fails one notification, never the batch. */
public class TemplateRenderException extends NotificationDomainException {

    public TemplateRenderException(String message) {
        super(message);
    }
}
