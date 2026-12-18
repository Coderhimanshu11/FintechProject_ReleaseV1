package com.fintech.platform.customer.adapter.in.rest;

import com.fintech.platform.customer.domain.exception.CustomerDomainException;
import com.fintech.platform.customer.domain.exception.CustomerNotFoundException;
import com.fintech.platform.customer.domain.exception.DocumentNotFoundException;
import com.fintech.platform.customer.domain.exception.IllegalKycTransitionException;
import com.fintech.platform.customer.domain.exception.IncompleteKycEvidenceException;
import com.fintech.platform.customer.domain.exception.UploadNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.HashMap;
import java.util.Map;

@RestControllerAdvice
class CustomerExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(CustomerExceptionHandler.class);

    @ExceptionHandler({CustomerNotFoundException.class, DocumentNotFoundException.class})
    ProblemDetail notFound(CustomerDomainException e) {
        return problem(HttpStatus.NOT_FOUND, "NOT_FOUND", e.getMessage());
    }

    /** Carries the missing checklist so the client can render exactly what is needed. */
    @ExceptionHandler(IncompleteKycEvidenceException.class)
    ProblemDetail incompleteEvidence(IncompleteKycEvidenceException e) {
        ProblemDetail detail = problem(HttpStatus.UNPROCESSABLE_ENTITY,
                "INCOMPLETE_KYC_EVIDENCE", e.getMessage());
        detail.setProperty("missingDocuments", e.missing().stream().map(Enum::name).sorted().toList());
        return detail;
    }

    @ExceptionHandler(UploadNotFoundException.class)
    ProblemDetail uploadMissing(UploadNotFoundException e) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "UPLOAD_NOT_FOUND", e.getMessage());
    }

    @ExceptionHandler(IllegalKycTransitionException.class)
    ProblemDetail illegalTransition(IllegalKycTransitionException e) {
        return problem(HttpStatus.CONFLICT, "ILLEGAL_KYC_TRANSITION", e.getMessage());
    }

    @ExceptionHandler(AccessDeniedException.class)
    ProblemDetail accessDenied(AccessDeniedException e) {
        return problem(HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail validation(MethodArgumentNotValidException e) {
        ProblemDetail detail = problem(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                "Request validation failed");
        Map<String, String> fieldErrors = new HashMap<>();
        e.getBindingResult().getFieldErrors()
                .forEach(fe -> fieldErrors.put(fe.getField(), fe.getDefaultMessage()));
        detail.setProperty("fieldErrors", fieldErrors);
        return detail;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail badRequest(IllegalArgumentException e) {
        return problem(HttpStatus.BAD_REQUEST, "INVALID_ARGUMENT", e.getMessage());
    }

    @ExceptionHandler(CustomerDomainException.class)
    ProblemDetail domain(CustomerDomainException e) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "CUSTOMER_RULE_VIOLATION", e.getMessage());
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception e) {
        log.error("Unhandled exception", e);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                "An unexpected error occurred");
    }

    private ProblemDetail problem(HttpStatus status, String code, String message) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(status, message);
        detail.setTitle(code);
        detail.setProperty("code", code);
        return detail;
    }
}
