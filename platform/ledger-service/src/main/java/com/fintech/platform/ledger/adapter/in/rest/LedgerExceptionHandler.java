package com.fintech.platform.ledger.adapter.in.rest;

import com.fintech.platform.ledger.domain.exception.AccountNotFoundException;
import com.fintech.platform.ledger.domain.exception.AccountNotPostableException;
import com.fintech.platform.ledger.domain.exception.DuplicateEntryRefException;
import com.fintech.platform.ledger.domain.exception.InsufficientFundsException;
import com.fintech.platform.ledger.domain.exception.LedgerDomainException;
import com.fintech.platform.ledger.domain.exception.UnbalancedEntryException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.HashMap;
import java.util.Map;

/** RFC 7807 problem responses — the platform-wide error contract. */
@RestControllerAdvice
class LedgerExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(LedgerExceptionHandler.class);

    @ExceptionHandler(UnbalancedEntryException.class)
    ProblemDetail unbalanced(UnbalancedEntryException e) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "UNBALANCED_ENTRY", e.getMessage());
    }

    @ExceptionHandler(InsufficientFundsException.class)
    ProblemDetail insufficientFunds(InsufficientFundsException e) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "INSUFFICIENT_FUNDS", e.getMessage());
    }

    @ExceptionHandler(AccountNotPostableException.class)
    ProblemDetail notPostable(AccountNotPostableException e) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "ACCOUNT_NOT_POSTABLE", e.getMessage());
    }

    @ExceptionHandler(AccountNotFoundException.class)
    ProblemDetail notFound(AccountNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "ACCOUNT_NOT_FOUND", e.getMessage());
    }

    @ExceptionHandler(DuplicateEntryRefException.class)
    ProblemDetail duplicateRef(DuplicateEntryRefException e) {
        return problem(HttpStatus.CONFLICT, "DUPLICATE_ENTRY_REF", e.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail badArgument(IllegalArgumentException e) {
        return problem(HttpStatus.BAD_REQUEST, "INVALID_ARGUMENT", e.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail validation(MethodArgumentNotValidException e) {
        ProblemDetail detail = problem(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                "Request validation failed");
        Map<String, String> fieldErrors = new HashMap<>();
        e.getBindingResult().getFieldErrors().forEach(fe ->
                fieldErrors.put(fe.getField(), fe.getDefaultMessage()));
        detail.setProperty("fieldErrors", fieldErrors);
        return detail;
    }

    @ExceptionHandler(LedgerDomainException.class)
    ProblemDetail domainFallback(LedgerDomainException e) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "LEDGER_RULE_VIOLATION", e.getMessage());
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
