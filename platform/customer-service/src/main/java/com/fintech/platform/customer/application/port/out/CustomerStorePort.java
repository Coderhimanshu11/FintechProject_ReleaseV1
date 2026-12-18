package com.fintech.platform.customer.application.port.out;

import com.fintech.platform.customer.application.port.in.CustomerUseCases.CustomerView;
import com.fintech.platform.customer.application.port.in.CustomerUseCases.DocumentView;
import com.fintech.platform.customer.domain.model.DocumentType;
import com.fintech.platform.customer.domain.model.KycStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface CustomerStorePort {

    CustomerView insert(NewCustomer customer) throws DuplicateUserException;

    Optional<CustomerView> findByUserId(UUID userId);

    Optional<CustomerView> findById(UUID customerId);

    /** CAS on the expected status so a double-click yields one decision, not two. */
    boolean transitionKyc(UUID customerId, KycStatus expected, KycStatus next,
                          String rejectionReason, String decidedBy, Instant now);

    List<CustomerView> pageByKycStatus(KycStatus status, int page, int size);

    long countByKycStatus(KycStatus status);

    UUID insertDocument(NewDocument document);

    Optional<StoredDocument> findDocument(UUID documentId);

    List<DocumentView> documentsOf(UUID customerId);

    Set<DocumentType> uploadedDocumentTypes(UUID customerId);

    void markDocumentUploaded(UUID documentId, String actualContentType, long actualSizeBytes,
                              Instant now);

    record NewCustomer(UUID id, UUID userId, String fullName, LocalDate dateOfBirth,
                       String phone, String addressLine, String city, String postalCode,
                       String countryCode, long monthlyIncomeMinor, Instant now) {
    }

    record NewDocument(UUID id, UUID customerId, DocumentType type, String storageKey,
                       String contentType, long declaredSizeBytes, Instant now) {
    }

    record StoredDocument(UUID id, UUID customerId, DocumentType type, String storageKey,
                          DocumentView view) {
    }

    class DuplicateUserException extends RuntimeException {
        public DuplicateUserException(UUID userId) {
            super("customer already exists for user " + userId);
        }
    }
}
