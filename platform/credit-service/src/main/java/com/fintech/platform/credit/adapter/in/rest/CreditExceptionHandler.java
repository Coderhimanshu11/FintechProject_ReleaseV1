package com.fintech.platform.credit.adapter.in.rest;

import com.fintech.platform.credit.application.port.out.CreditStorePort.DuplicateClientKeyException;
import com.fintech.platform.credit.application.port.out.LedgerPort.LedgerUnavailableException;
import com.fintech.platform.credit.domain.exception.ApplicationNotFoundException;
import com.fintech.platform.credit.domain.exception.IllegalStateTransitionException;
import com.fintech.platform.credit.domain.exception.InvalidLoanTermsException;
import com.fintech.platform.credit.domain.exception.InvalidRepaymentException;
import com.fintech.platform.credit.domain.exception.LoanNotFoundException;
import com.fintech.platform.credit.domain.exception.NotEligibleException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.URI;

/**
 * RFC 7807 {@code application/problem+json} for every failure, matching the rest of the
 * platform.
 *
 * <p>Each mapping answers one question for the client: <em>should I retry?</em> A 409 or
 * 422 means no — the request will not become valid by repeating it. A 503 means yes, with
 * the same idempotency key, because nothing was claimed.
 */
@RestControllerAdvice
class CreditExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(CreditExceptionHandler.class);
    private static final String BASE_TYPE = "https://fintech.example/problems/";

    @ExceptionHandler({LoanNotFoundException.class, ApplicationNotFoundException.class})
    ProblemDetail onNotFound(RuntimeException e) {
        return problem(HttpStatus.NOT_FOUND, "not-found", "Not found", e.getMessage());
    }

    @ExceptionHandler(IllegalStateTransitionException.class)
    ProblemDetail onIllegalTransition(IllegalStateTransitionException e) {
        return problem(HttpStatus.CONFLICT, "illegal-state", "Illegal state transition",
                e.getMessage());
    }

    @ExceptionHandler(DuplicateClientKeyException.class)
    ProblemDetail onDuplicateKey(DuplicateClientKeyException e) {
        return problem(HttpStatus.CONFLICT, "idempotency-conflict",
                "Idempotency key reused with a different request", e.getMessage());
    }

    @ExceptionHandler(NotEligibleException.class)
    ProblemDetail onNotEligible(NotEligibleException e) {
        ProblemDetail detail = problem(HttpStatus.UNPROCESSABLE_ENTITY, "not-eligible",
                "Not eligible for credit", e.getMessage());
        // The reason code is machine-readable on purpose: adverse-action handling is a
        // regulatory obligation and a client should not be parsing prose to satisfy it.
        detail.setProperty("code", e.reasonCode());
        return detail;
    }

    @ExceptionHandler({InvalidLoanTermsException.class, InvalidRepaymentException.class})
    ProblemDetail onInvalid(RuntimeException e) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "invalid-request", "Invalid request",
                e.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail onValidation(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + " " + error.getDefaultMessage())
                .reduce((a, b) -> a + "; " + b)
                .orElse("validation failed");
        return problem(HttpStatus.BAD_REQUEST, "validation-failed", "Validation failed", message);
    }

    @ExceptionHandler(LedgerUnavailableException.class)
    ProblemDetail onLedgerUnavailable(LedgerUnavailableException e) {
        log.warn("Ledger unavailable: {}", e.getMessage());
        ProblemDetail detail = problem(HttpStatus.SERVICE_UNAVAILABLE, "ledger-unavailable",
                "Ledger temporarily unavailable",
                "The request was not applied. Retry with the same Idempotency-Key.");
        detail.setProperty("retryable", true);
        return detail;
    }

    /**
     * Authorization denials must surface as 403, not as a 500 from the catch-all below.
     *
     * <p>This handler exists because the generic {@code Exception} mapping silently
     * swallowed {@link AccessDeniedException} and reported "internal error" — which
     * makes a working access control look like a broken service, hides real intrusion
     * attempts in the 5xx noise, and tells the caller to retry something that will never
     * succeed.
     */
    @ExceptionHandler(AccessDeniedException.class)
    ProblemDetail onAccessDenied(AccessDeniedException e) {
        log.warn("Access denied: {}", e.getMessage());
        return problem(HttpStatus.FORBIDDEN, "access-denied", "Access denied",
                "The authenticated caller is not permitted to perform this operation");
    }

    @ExceptionHandler(AuthenticationException.class)
    ProblemDetail onUnauthenticated(AuthenticationException e) {
        return problem(HttpStatus.UNAUTHORIZED, "unauthenticated", "Authentication required",
                "A valid bearer token is required for this operation");
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail onUnexpected(Exception e) {
        // Logged in full, returned in outline: stack traces and internal messages are
        // reconnaissance for an attacker and noise for a client.
        log.error("Unhandled exception", e);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "internal-error", "Internal error",
                "An unexpected error occurred");
    }

    private static ProblemDetail problem(HttpStatus status, String type, String title,
                                         String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(BASE_TYPE + type));
        problem.setTitle(title);
        return problem;
    }
}
