package com.fintech.platform.customer.domain.exception;

import java.util.UUID;

public class DocumentNotFoundException extends CustomerDomainException {

    public DocumentNotFoundException(UUID documentId) {
        super("Document not found: " + documentId);
    }
}
