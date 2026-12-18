package com.fintech.platform.identity.adapter.in.rest;

import com.fintech.platform.identity.domain.exception.IdentityDomainException;
import com.fintech.platform.identity.domain.exception.InvalidCredentialsException;
import com.fintech.platform.identity.domain.exception.InvalidTokenException;
import com.fintech.platform.identity.domain.exception.MfaException;
import com.fintech.platform.identity.domain.exception.TokenReuseException;
import com.fintech.platform.identity.domain.exception.UserAlreadyExistsException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.HashMap;
import java.util.Map;

@RestControllerAdvice
class IdentityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(IdentityExceptionHandler.class);

    @ExceptionHandler(InvalidCredentialsException.class)
    ProblemDetail invalidCredentials(InvalidCredentialsException e) {
        return problem(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", e.getMessage());
    }

    @ExceptionHandler(TokenReuseException.class)
    ProblemDetail tokenReuse(TokenReuseException e) {
        return problem(HttpStatus.UNAUTHORIZED, "TOKEN_REUSED", e.getMessage());
    }

    @ExceptionHandler(InvalidTokenException.class)
    ProblemDetail invalidToken(InvalidTokenException e) {
        return problem(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", e.getMessage());
    }

    @ExceptionHandler(UserAlreadyExistsException.class)
    ProblemDetail duplicate(UserAlreadyExistsException e) {
        return problem(HttpStatus.CONFLICT, "USER_EXISTS", e.getMessage());
    }

    @ExceptionHandler(MfaException.class)
    ProblemDetail mfaState(MfaException e) {
        return problem(HttpStatus.CONFLICT, "MFA_STATE", e.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail badRequest(IllegalArgumentException e) {
        return problem(HttpStatus.BAD_REQUEST, "INVALID_ARGUMENT", e.getMessage());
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

    @ExceptionHandler(IdentityDomainException.class)
    ProblemDetail domain(IdentityDomainException e) {
        return problem(HttpStatus.BAD_REQUEST, "IDENTITY_ERROR", e.getMessage());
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
