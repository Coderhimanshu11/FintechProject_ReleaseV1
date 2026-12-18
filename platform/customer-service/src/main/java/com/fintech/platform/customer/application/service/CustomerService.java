package com.fintech.platform.customer.application.service;

import com.fintech.platform.commons.id.Uuids;
import com.fintech.platform.customer.application.event.CustomerEvents;
import com.fintech.platform.customer.application.port.in.CustomerUseCases;
import com.fintech.platform.customer.application.port.out.CustomerStorePort;
import com.fintech.platform.customer.application.port.out.CustomerStorePort.DuplicateUserException;
import com.fintech.platform.customer.application.port.out.CustomerStorePort.NewDocument;
import com.fintech.platform.customer.application.port.out.CustomerStorePort.StoredDocument;
import com.fintech.platform.customer.application.port.out.DocumentStoragePort;
import com.fintech.platform.customer.application.port.out.DocumentStoragePort.ObjectMetadata;
import com.fintech.platform.customer.application.port.out.DocumentStoragePort.PresignedUrl;
import com.fintech.platform.customer.domain.exception.CustomerNotFoundException;
import com.fintech.platform.customer.domain.exception.DocumentNotFoundException;
import com.fintech.platform.customer.domain.exception.UploadNotFoundException;
import com.fintech.platform.customer.domain.model.DocumentType;
import com.fintech.platform.customer.domain.model.KycStatus;
import com.fintech.platform.customer.domain.service.KycReadinessPolicy;
import com.fintech.platform.outbox.OutboxAppender;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Customer profiles and the KYC workflow.
 *
 * <p>Two invariants drive the design. First, <em>the client is never trusted about
 * uploads</em>: a confirmation is only accepted after object storage confirms the object
 * exists, and the recorded size/content-type come from storage, not from the request.
 * Second, <em>KYC decisions and their events are atomic</em>: the status CAS and the
 * outbox insert share one transaction, so no consumer can see a verified customer that
 * the database disagrees about — or miss one it agrees with.
 */
@Service
public class CustomerService implements CustomerUseCases {

    private static final Logger log = LoggerFactory.getLogger(CustomerService.class);

    private final CustomerStorePort store;
    private final DocumentStoragePort storage;
    private final OutboxAppender outbox;
    private final CustomerRegistrationTransaction registrationTransaction;
    private final KycReadinessPolicy readinessPolicy = new KycReadinessPolicy();
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    public CustomerService(CustomerStorePort store, DocumentStoragePort storage,
                           OutboxAppender outbox,
                           CustomerRegistrationTransaction registrationTransaction,
                           Clock clock, MeterRegistry meterRegistry) {
        this.store = store;
        this.storage = storage;
        this.outbox = outbox;
        this.registrationTransaction = registrationTransaction;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
    }

    /**
     * Idempotent on the authenticated user. Deliberately <em>not</em> {@code @Transactional}:
     * the insert runs in {@link CustomerRegistrationTransaction}, so a duplicate-key
     * race can be recovered by reading in a fresh transaction (see that class).
     */
    @Override
    public CustomerResult register(RegisterCustomerCommand command) {
        Optional<CustomerView> existing = store.findByUserId(command.userId());
        if (existing.isPresent()) {
            return new CustomerResult(existing.get(), true);
        }
        try {
            return new CustomerResult(registrationTransaction.createNew(command), false);
        } catch (DuplicateUserException e) {
            return new CustomerResult(requireByUserId(command.userId()), true);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public CustomerView byUserId(UUID userId) {
        return requireByUserId(userId);
    }

    @Override
    @Transactional
    public UploadTicket requestUpload(UUID userId, DocumentType type, String contentType,
                                      long declaredSizeBytes) {
        CustomerView customer = requireByUserId(userId);
        UUID documentId = Uuids.v7();
        // Key includes the customer id so a bucket policy can scope access per customer.
        String storageKey = "kyc/%s/%s/%s".formatted(customer.id(), type.name().toLowerCase(),
                documentId);
        store.insertDocument(new NewDocument(documentId, customer.id(), type, storageKey,
                contentType, declaredSizeBytes, clock.instant()));
        PresignedUrl presigned = storage.presignUpload(storageKey, contentType);
        return new UploadTicket(documentId, presigned.url(), presigned.expiresAt());
    }

    @Override
    @Transactional
    public DocumentView confirmUpload(UUID userId, UUID documentId) {
        CustomerView customer = requireByUserId(userId);
        StoredDocument document = requireOwnedDocument(customer.id(), documentId);

        ObjectMetadata metadata = storage.head(document.storageKey())
                .orElseThrow(() -> new UploadNotFoundException(document.storageKey()));

        Instant now = clock.instant();
        store.markDocumentUploaded(documentId, metadata.contentType(), metadata.sizeBytes(), now);
        meterRegistry.counter("kyc_documents_uploaded_total",
                "type", document.type().name()).increment();
        return store.findDocument(documentId).orElseThrow().view();
    }

    @Override
    @Transactional(readOnly = true)
    public List<DocumentView> documents(UUID userId) {
        return store.documentsOf(requireByUserId(userId).id());
    }

    @Override
    @Transactional(readOnly = true)
    public String downloadUrl(UUID userId, UUID documentId) {
        CustomerView customer = requireByUserId(userId);
        StoredDocument document = requireOwnedDocument(customer.id(), documentId);
        return storage.presignDownload(document.storageKey()).url();
    }

    @Override
    @Transactional
    public CustomerView submitForReview(UUID userId) {
        CustomerView customer = requireByUserId(userId);
        customer.kycStatus().ensureCanTransitionTo(KycStatus.PENDING_REVIEW);
        readinessPolicy.ensureReadyForReview(store.uploadedDocumentTypes(customer.id()));

        store.transitionKyc(customer.id(), customer.kycStatus(), KycStatus.PENDING_REVIEW,
                null, null, clock.instant());
        meterRegistry.counter("kyc_submissions_total").increment();
        return store.findById(customer.id()).orElseThrow();
    }

    @Override
    @Transactional
    public CustomerView decide(UUID customerId, KycDecisionCommand command) {
        CustomerView customer = store.findById(customerId)
                .orElseThrow(() -> new CustomerNotFoundException(customerId.toString()));
        KycStatus target = command.approved() ? KycStatus.VERIFIED : KycStatus.REJECTED;
        customer.kycStatus().ensureCanTransitionTo(target);

        Instant now = clock.instant();
        boolean claimed = store.transitionKyc(customerId, KycStatus.PENDING_REVIEW, target,
                command.approved() ? null : command.rejectionReason(), command.decidedBy(), now);
        if (claimed) {
            appendDecisionEvent(customer, target, command, now);
            meterRegistry.counter("kyc_decisions_total", "decision", target.name()).increment();
            log.info("KYC decision {} for customer {} by {}", target, customerId,
                    command.decidedBy());
        }
        return store.findById(customerId).orElseThrow();
    }

    @Override
    @Transactional(readOnly = true)
    public List<CustomerView> byKycStatus(KycStatus status, int page, int size) {
        return store.pageByKycStatus(status, page, Math.min(size, 200));
    }

    private void appendDecisionEvent(CustomerView customer, KycStatus target,
                                     KycDecisionCommand command, Instant now) {
        if (target == KycStatus.VERIFIED) {
            outbox.append(customer.id().toString(), CustomerEvents.KYC_VERIFIED_TYPE,
                    CustomerEvents.VERSION,
                    new CustomerEvents.KycVerified(customer.id(), customer.userId(),
                            customer.countryCode(), customer.monthlyIncomeMinor(),
                        command.decidedBy(), now));
        } else {
            outbox.append(customer.id().toString(), CustomerEvents.KYC_REJECTED_TYPE,
                    CustomerEvents.VERSION,
                    new CustomerEvents.KycRejected(customer.id(), customer.userId(),
                            command.rejectionReason(), command.decidedBy(), now));
        }
    }

    private CustomerView requireByUserId(UUID userId) {
        return store.findByUserId(userId)
                .orElseThrow(() -> new CustomerNotFoundException("user " + userId));
    }

    /**
     * Ownership check before any document operation — the subject comes from the JWT,
     * never from the request body, so one customer can never read another's documents.
     */
    private StoredDocument requireOwnedDocument(UUID customerId, UUID documentId) {
        StoredDocument document = store.findDocument(documentId)
                .orElseThrow(() -> new DocumentNotFoundException(documentId));
        if (!document.customerId().equals(customerId)) {
            throw new DocumentNotFoundException(documentId);
        }
        return document;
    }
}
