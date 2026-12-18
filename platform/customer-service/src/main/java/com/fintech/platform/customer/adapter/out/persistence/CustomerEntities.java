package com.fintech.platform.customer.adapter.out.persistence;

import com.fintech.platform.customer.domain.model.DocumentStatus;
import com.fintech.platform.customer.domain.model.DocumentType;
import com.fintech.platform.customer.domain.model.KycStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "customers")
class CustomerEntity {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false, unique = true)
    private UUID userId;

    @Column(name = "full_name", nullable = false, length = 120)
    private String fullName;

    @Column(name = "date_of_birth", nullable = false)
    private LocalDate dateOfBirth;

    @Column(nullable = false, length = 32)
    private String phone;

    @Column(name = "address_line", nullable = false, length = 255)
    private String addressLine;

    @Column(nullable = false, length = 80)
    private String city;

    @Column(name = "postal_code", nullable = false, length = 16)
    private String postalCode;

    @Column(name = "country_code", nullable = false, length = 2)
    private String countryCode;

    @Column(name = "monthly_income_minor", nullable = false)
    private long monthlyIncomeMinor;

    @Enumerated(EnumType.STRING)
    @Column(name = "kyc_status", nullable = false, length = 20)
    private KycStatus kycStatus;

    @Column(name = "kyc_rejection_reason", length = 255)
    private String kycRejectionReason;

    @Column(name = "kyc_decided_at")
    private Instant kycDecidedAt;

    @Column(name = "kyc_decided_by", length = 64)
    private String kycDecidedBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(nullable = false)
    private long version;

    protected CustomerEntity() {
    }

    CustomerEntity(UUID id, UUID userId, String fullName, LocalDate dateOfBirth, String phone,
                   String addressLine, String city, String postalCode, String countryCode,
                   long monthlyIncomeMinor, Instant now) {
        this.id = id;
        this.userId = userId;
        this.fullName = fullName;
        this.dateOfBirth = dateOfBirth;
        this.phone = phone;
        this.addressLine = addressLine;
        this.city = city;
        this.postalCode = postalCode;
        this.countryCode = countryCode;
        this.monthlyIncomeMinor = monthlyIncomeMinor;
        this.kycStatus = KycStatus.NOT_STARTED;
        this.createdAt = now;
        this.updatedAt = now;
        this.version = 0;
    }

    UUID getId() {
        return id;
    }

    UUID getUserId() {
        return userId;
    }

    String getFullName() {
        return fullName;
    }

    LocalDate getDateOfBirth() {
        return dateOfBirth;
    }

    String getPhone() {
        return phone;
    }

    String getAddressLine() {
        return addressLine;
    }

    String getCity() {
        return city;
    }

    String getPostalCode() {
        return postalCode;
    }

    String getCountryCode() {
        return countryCode;
    }

    long getMonthlyIncomeMinor() {
        return monthlyIncomeMinor;
    }

    KycStatus getKycStatus() {
        return kycStatus;
    }

    String getKycRejectionReason() {
        return kycRejectionReason;
    }

    Instant getKycDecidedAt() {
        return kycDecidedAt;
    }

    String getKycDecidedBy() {
        return kycDecidedBy;
    }

    Instant getCreatedAt() {
        return createdAt;
    }
}

@Entity
@Table(name = "kyc_documents")
class DocumentEntity {

    @Id
    private UUID id;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private DocumentType type;

    @Column(name = "storage_key", nullable = false, unique = true, length = 512)
    private String storageKey;

    @Column(name = "content_type", length = 100)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DocumentStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "uploaded_at")
    private Instant uploadedAt;

    protected DocumentEntity() {
    }

    DocumentEntity(UUID id, UUID customerId, DocumentType type, String storageKey,
                   String contentType, long declaredSizeBytes, Instant now) {
        this.id = id;
        this.customerId = customerId;
        this.type = type;
        this.storageKey = storageKey;
        this.contentType = contentType;
        this.sizeBytes = declaredSizeBytes;
        this.status = DocumentStatus.PENDING_UPLOAD;
        this.createdAt = now;
    }

    UUID getId() {
        return id;
    }

    UUID getCustomerId() {
        return customerId;
    }

    DocumentType getType() {
        return type;
    }

    String getStorageKey() {
        return storageKey;
    }

    String getContentType() {
        return contentType;
    }

    long getSizeBytes() {
        return sizeBytes;
    }

    DocumentStatus getStatus() {
        return status;
    }

    Instant getCreatedAt() {
        return createdAt;
    }

    Instant getUploadedAt() {
        return uploadedAt;
    }

    /** Overwrites the client's declared values with what storage actually holds. */
    void markUploaded(String actualContentType, long actualSizeBytes, Instant now) {
        this.contentType = actualContentType;
        this.sizeBytes = actualSizeBytes;
        this.status = DocumentStatus.UPLOADED;
        this.uploadedAt = now;
    }
}
