package com.fintech.platform.customer.domain.exception;

public class CustomerNotFoundException extends CustomerDomainException {

    public CustomerNotFoundException(String ref) {
        super("Customer not found: " + ref);
    }
}
