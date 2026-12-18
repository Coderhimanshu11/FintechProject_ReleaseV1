package com.fintech.platform.customer.domain.model;

public enum DocumentStatus {
    /** Pre-signed URL issued; the object may or may not exist yet. */
    PENDING_UPLOAD,
    /** Confirmed present in object storage with its real size recorded. */
    UPLOADED
}
