package com.fintech.platform.customer.adapter.in.rest;

import com.fintech.platform.customer.application.port.in.CustomerUseCases.CustomerView;
import com.fintech.platform.customer.application.port.in.CustomerUseCases.DocumentView;
import com.fintech.platform.customer.application.port.in.CustomerUseCases.KycDecisionCommand;
import com.fintech.platform.customer.application.port.in.CustomerUseCases.RegisterCustomerCommand;
import com.fintech.platform.customer.application.port.in.CustomerUseCases.UploadTicket;
import com.fintech.platform.customer.domain.model.DocumentStatus;
import com.fintech.platform.customer.domain.model.DocumentType;
import com.fintech.platform.customer.domain.model.KycStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

final class CustomerDtos {

    private CustomerDtos() {
    }

    record RegisterCustomerRequest(
            @NotBlank @Size(max = 120) String fullName,
            @NotNull @Past LocalDate dateOfBirth,
            @NotBlank @Size(max = 32) String phone,
            @NotBlank @Size(max = 255) String addressLine,
            @NotBlank @Size(max = 80) String city,
            @NotBlank @Size(max = 16) String postalCode,
            @NotBlank @Pattern(regexp = "^[A-Za-z]{2}$", message = "ISO 3166-1 alpha-2")
            String countryCode,
            @PositiveOrZero long monthlyIncomeMinor
    ) {
        RegisterCustomerCommand toCommand(UUID userId) {
            return new RegisterCustomerCommand(userId, fullName, dateOfBirth, phone,
                    addressLine, city, postalCode, countryCode, monthlyIncomeMinor);
        }
    }

    record UploadRequest(
            @NotNull DocumentType type,
            @NotBlank @Size(max = 100) String contentType,
            @Positive long sizeBytes
    ) {
    }

    record KycDecisionRequest(
            boolean approved,
            @Size(max = 255) String rejectionReason
    ) {
        KycDecisionCommand toCommand(String decidedBy) {
            return new KycDecisionCommand(approved, rejectionReason, decidedBy);
        }
    }

    record CustomerResponse(UUID id, String fullName, LocalDate dateOfBirth, String phone,
                            String addressLine, String city, String postalCode,
                            String countryCode, long monthlyIncomeMinor,
                            KycStatus kycStatus, String kycRejectionReason,
                            Instant kycDecidedAt, Instant createdAt) {
        static CustomerResponse from(CustomerView view) {
            return new CustomerResponse(view.id(), view.fullName(), view.dateOfBirth(),
                    view.phone(), view.addressLine(), view.city(), view.postalCode(),
                    view.countryCode(), view.monthlyIncomeMinor(), view.kycStatus(),
                    view.kycRejectionReason(),
                    view.kycDecidedAt(), view.createdAt());
        }
    }

    record DocumentResponse(UUID id, DocumentType type, DocumentStatus status,
                            String contentType, long sizeBytes, Instant createdAt,
                            Instant uploadedAt) {
        static DocumentResponse from(DocumentView view) {
            return new DocumentResponse(view.id(), view.type(), view.status(),
                    view.contentType(), view.sizeBytes(), view.createdAt(), view.uploadedAt());
        }
    }

    record UploadTicketResponse(UUID documentId, String uploadUrl, Instant expiresAt) {
        static UploadTicketResponse from(UploadTicket ticket) {
            return new UploadTicketResponse(ticket.documentId(), ticket.uploadUrl(),
                    ticket.expiresAt());
        }
    }

    record DownloadUrlResponse(String downloadUrl) {
    }
}
