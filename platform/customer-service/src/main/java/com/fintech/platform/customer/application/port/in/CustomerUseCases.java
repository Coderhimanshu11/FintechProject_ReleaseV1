package com.fintech.platform.customer.application.port.in;

import com.fintech.platform.customer.domain.model.DocumentStatus;
import com.fintech.platform.customer.domain.model.DocumentType;
import com.fintech.platform.customer.domain.model.KycStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Inbound contracts for the customer/KYC context. */
public interface CustomerUseCases {

    /** Idempotent on {@code userId}: a retry returns the existing profile. */
    CustomerResult register(RegisterCustomerCommand command);

    CustomerView byUserId(UUID userId);

    UploadTicket requestUpload(UUID userId, DocumentType type, String contentType,
                              long declaredSizeBytes);

    DocumentView confirmUpload(UUID userId, UUID documentId);

    List<DocumentView> documents(UUID userId);

    String downloadUrl(UUID userId, UUID documentId);

    CustomerView submitForReview(UUID userId);

    CustomerView decide(UUID customerId, KycDecisionCommand command);

    List<CustomerView> byKycStatus(KycStatus status, int page, int size);

    record RegisterCustomerCommand(UUID userId, String fullName, LocalDate dateOfBirth,
                                   String phone, String addressLine, String city,
                                   String postalCode, String countryCode,
                                   long monthlyIncomeMinor) {
    }

    record KycDecisionCommand(boolean approved, String rejectionReason, String decidedBy) {
    }

    record CustomerResult(CustomerView customer, boolean alreadyExisted) {
    }

    record CustomerView(UUID id, UUID userId, String fullName, LocalDate dateOfBirth,
                        String phone, String addressLine, String city, String postalCode,
                        String countryCode, long monthlyIncomeMinor,
                        KycStatus kycStatus, String kycRejectionReason,
                        Instant kycDecidedAt, String kycDecidedBy, Instant createdAt) {
    }

    record DocumentView(UUID id, DocumentType type, DocumentStatus status, String contentType,
                        long sizeBytes, Instant createdAt, Instant uploadedAt) {
    }

    /** The pre-signed PUT the client uploads to directly — bytes never touch this service. */
    record UploadTicket(UUID documentId, String uploadUrl, Instant expiresAt) {
    }
}
