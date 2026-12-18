package org.example.fintech.exception;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.example.fintech.logging.MdcKeys;
import org.slf4j.MDC;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * Uniform error body. {@code requestId} matches the {@code X-Request-Id}
 * response header and the {@code rid=} field in the server logs, so a client
 * error report can be tied to the exact log lines that produced it.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorResponse(
        int status,
        String error,
        String message,
        String path,
        String requestId,
        LocalDateTime timestamp,
        Map<String, String> fieldErrors
) {
    public static ErrorResponse of(int status, String error, String message) {
        return of(status, error, message, null);
    }

    public static ErrorResponse of(int status, String error, String message, Map<String, String> fieldErrors) {
        return new ErrorResponse(status, error, message,
                MDC.get(MdcKeys.PATH), MDC.get(MdcKeys.REQUEST_ID), LocalDateTime.now(), fieldErrors);
    }
}
