package com.fintech.platform.credit.domain.model;

/** Installment lifecycle. PARTIAL exists because customers pay what they can. */
public enum InstallmentStatus {

    SCHEDULED,
    DUE,
    PARTIAL,
    PAID,
    OVERDUE;

    public boolean isSettled() {
        return this == PAID;
    }

    /** Statuses the nightly sweep may still act on. */
    public boolean isOpen() {
        return this != PAID;
    }
}
