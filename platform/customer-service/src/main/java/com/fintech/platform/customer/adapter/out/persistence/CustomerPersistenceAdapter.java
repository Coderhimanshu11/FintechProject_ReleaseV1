package com.fintech.platform.customer.adapter.out.persistence;

import com.fintech.platform.customer.application.port.in.CustomerUseCases.CustomerView;
import com.fintech.platform.customer.application.port.in.CustomerUseCases.DocumentView;
import com.fintech.platform.customer.application.port.out.CustomerStorePort;
import com.fintech.platform.customer.domain.model.DocumentStatus;
import com.fintech.platform.customer.domain.model.DocumentType;
import com.fintech.platform.customer.domain.model.KycStatus;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Component
class CustomerPersistenceAdapter implements CustomerStorePort {

    private final CustomerJpaRepository customers;
    private final DocumentJpaRepository documents;

    CustomerPersistenceAdapter(CustomerJpaRepository customers, DocumentJpaRepository documents) {
        this.customers = customers;
        this.documents = documents;
    }

    @Override
    @Transactional
    public CustomerView insert(NewCustomer customer) {
        try {
            return toView(customers.saveAndFlush(new CustomerEntity(customer.id(),
                    customer.userId(), customer.fullName(), customer.dateOfBirth(),
                    customer.phone(), customer.addressLine(), customer.city(),
                    customer.postalCode(), customer.countryCode(),
                    customer.monthlyIncomeMinor(), customer.now())));
        } catch (DataIntegrityViolationException e) {
            throw new DuplicateUserException(customer.userId());
        }
    }

    @Override
    public Optional<CustomerView> findByUserId(UUID userId) {
        return customers.findByUserId(userId).map(CustomerPersistenceAdapter::toView);
    }

    @Override
    public Optional<CustomerView> findById(UUID customerId) {
        return customers.findById(customerId).map(CustomerPersistenceAdapter::toView);
    }

    @Override
    @Transactional
    public boolean transitionKyc(UUID customerId, KycStatus expected, KycStatus next,
                                 String rejectionReason, String decidedBy, Instant now) {
        return customers.transitionKyc(customerId, expected, next, rejectionReason,
                decidedBy, now) == 1;
    }

    @Override
    public List<CustomerView> pageByKycStatus(KycStatus status, int page, int size) {
        return customers.findByKycStatusOrderByUpdatedAtAsc(status, PageRequest.of(page, size))
                .map(CustomerPersistenceAdapter::toView)
                .getContent();
    }

    @Override
    public long countByKycStatus(KycStatus status) {
        return customers.countByKycStatus(status);
    }

    @Override
    @Transactional
    public UUID insertDocument(NewDocument document) {
        return documents.save(new DocumentEntity(document.id(), document.customerId(),
                document.type(), document.storageKey(), document.contentType(),
                document.declaredSizeBytes(), document.now())).getId();
    }

    @Override
    public Optional<StoredDocument> findDocument(UUID documentId) {
        return documents.findById(documentId).map(entity -> new StoredDocument(entity.getId(),
                entity.getCustomerId(), entity.getType(), entity.getStorageKey(),
                toView(entity)));
    }

    @Override
    public List<DocumentView> documentsOf(UUID customerId) {
        return documents.findByCustomerIdOrderByCreatedAtAsc(customerId).stream()
                .map(CustomerPersistenceAdapter::toView)
                .toList();
    }

    @Override
    public Set<DocumentType> uploadedDocumentTypes(UUID customerId) {
        List<DocumentType> types = documents.uploadedTypes(customerId, DocumentStatus.UPLOADED);
        return types.isEmpty() ? EnumSet.noneOf(DocumentType.class) : EnumSet.copyOf(types);
    }

    @Override
    @Transactional
    public void markDocumentUploaded(UUID documentId, String actualContentType,
                                     long actualSizeBytes, Instant now) {
        documents.findById(documentId)
                .ifPresent(entity -> entity.markUploaded(actualContentType, actualSizeBytes, now));
    }

    private static CustomerView toView(CustomerEntity e) {
        return new CustomerView(e.getId(), e.getUserId(), e.getFullName(), e.getDateOfBirth(),
                e.getPhone(), e.getAddressLine(), e.getCity(), e.getPostalCode(),
                e.getCountryCode(), e.getMonthlyIncomeMinor(),
                e.getKycStatus(), e.getKycRejectionReason(),
                e.getKycDecidedAt(), e.getKycDecidedBy(), e.getCreatedAt());
    }

    private static DocumentView toView(DocumentEntity e) {
        return new DocumentView(e.getId(), e.getType(), e.getStatus(), e.getContentType(),
                e.getSizeBytes(), e.getCreatedAt(), e.getUploadedAt());
    }
}
