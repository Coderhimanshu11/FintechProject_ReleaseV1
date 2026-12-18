package com.fintech.platform.customer.adapter.in.rest;

import com.fintech.platform.customer.adapter.in.rest.CustomerDtos.CustomerResponse;
import com.fintech.platform.customer.adapter.in.rest.CustomerDtos.DocumentResponse;
import com.fintech.platform.customer.adapter.in.rest.CustomerDtos.DownloadUrlResponse;
import com.fintech.platform.customer.adapter.in.rest.CustomerDtos.KycDecisionRequest;
import com.fintech.platform.customer.adapter.in.rest.CustomerDtos.RegisterCustomerRequest;
import com.fintech.platform.customer.adapter.in.rest.CustomerDtos.UploadRequest;
import com.fintech.platform.customer.adapter.in.rest.CustomerDtos.UploadTicketResponse;
import com.fintech.platform.customer.application.port.in.CustomerUseCases;
import com.fintech.platform.customer.application.port.in.CustomerUseCases.CustomerResult;
import com.fintech.platform.customer.domain.model.KycStatus;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

/**
 * The authenticated subject is the only source of customer identity on {@code /me}
 * routes — a client-supplied id is never trusted, which is what keeps one customer from
 * reading another's KYC file.
 */
@RestController
@RequestMapping("/v1/customers")
class CustomerController {

    private final CustomerUseCases customers;

    CustomerController(CustomerUseCases customers) {
        this.customers = customers;
    }

    @PostMapping
    ResponseEntity<CustomerResponse> register(Principal principal,
                                              @Valid @RequestBody RegisterCustomerRequest request) {
        CustomerResult result = customers.register(request.toCommand(subject(principal)));
        return ResponseEntity
                .status(result.alreadyExisted() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(CustomerResponse.from(result.customer()));
    }

    @GetMapping("/me")
    CustomerResponse me(Principal principal) {
        return CustomerResponse.from(customers.byUserId(subject(principal)));
    }

    @PostMapping("/me/documents")
    @org.springframework.web.bind.annotation.ResponseStatus(HttpStatus.CREATED)
    UploadTicketResponse requestUpload(Principal principal,
                                       @Valid @RequestBody UploadRequest request) {
        return UploadTicketResponse.from(customers.requestUpload(subject(principal),
                request.type(), request.contentType(), request.sizeBytes()));
    }

    @PostMapping("/me/documents/{documentId}/confirm")
    DocumentResponse confirmUpload(Principal principal, @PathVariable UUID documentId) {
        return DocumentResponse.from(customers.confirmUpload(subject(principal), documentId));
    }

    @GetMapping("/me/documents")
    List<DocumentResponse> documents(Principal principal) {
        return customers.documents(subject(principal)).stream()
                .map(DocumentResponse::from)
                .toList();
    }

    @GetMapping("/me/documents/{documentId}/download-url")
    DownloadUrlResponse downloadUrl(Principal principal, @PathVariable UUID documentId) {
        return new DownloadUrlResponse(customers.downloadUrl(subject(principal), documentId));
    }

    @PostMapping("/me/kyc/submit")
    CustomerResponse submit(Principal principal) {
        return CustomerResponse.from(customers.submitForReview(subject(principal)));
    }

    @PostMapping("/{customerId}/kyc/decision")
    @PreAuthorize("hasRole('ADMIN')")
    CustomerResponse decide(Principal principal, @PathVariable UUID customerId,
                            @Valid @RequestBody KycDecisionRequest request) {
        return CustomerResponse.from(
                customers.decide(customerId, request.toCommand(principal.getName())));
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    List<CustomerResponse> reviewQueue(@RequestParam(defaultValue = "PENDING_REVIEW")
                                       KycStatus kycStatus,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "50") int size) {
        return customers.byKycStatus(kycStatus, page, size).stream()
                .map(CustomerResponse::from)
                .toList();
    }

    private static UUID subject(Principal principal) {
        return UUID.fromString(principal.getName());
    }
}
