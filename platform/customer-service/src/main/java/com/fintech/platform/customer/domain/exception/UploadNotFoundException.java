package com.fintech.platform.customer.domain.exception;

/** The client confirmed an upload that object storage does not have. */
public class UploadNotFoundException extends CustomerDomainException {

    public UploadNotFoundException(String storageKey) {
        super("No uploaded object found for key " + storageKey);
    }
}
