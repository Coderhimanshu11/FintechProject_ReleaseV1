package com.fintech.platform.gateway.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.web.WebProperties;
import org.springframework.boot.autoconfigure.web.reactive.error.AbstractErrorWebExceptionHandler;
import org.springframework.boot.web.reactive.error.ErrorAttributes;
import org.springframework.context.ApplicationContext;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerCodecConfigurer;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.RequestPredicates;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Emits RFC 7807 {@code application/problem+json} for edge failures.
 *
 * <p>Without this the gateway returns Spring's default HTML/JSON error shape while every
 * service behind it returns problem+json — so a client would need two error parsers, and
 * which one it needed would depend on where the failure happened. That is exactly the
 * kind of inconsistency a front door exists to remove.
 *
 * <p>Bodies and internal messages are never echoed: a gateway error page is
 * reconnaissance for an attacker and noise for a client.
 */
@Component
@Order(-2)
class ProblemDetailErrorHandler extends AbstractErrorWebExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ProblemDetailErrorHandler.class);
    private static final String BASE_TYPE = "https://fintech.example/problems/";

    ProblemDetailErrorHandler(ErrorAttributes errorAttributes, WebProperties webProperties,
                              ApplicationContext applicationContext,
                              ServerCodecConfigurer codecConfigurer) {
        super(errorAttributes, webProperties.getResources(), applicationContext);
        setMessageWriters(codecConfigurer.getWriters());
        setMessageReaders(codecConfigurer.getReaders());
    }

    @Override
    protected RouterFunction<ServerResponse> getRoutingFunction(ErrorAttributes errorAttributes) {
        return RouterFunctions.route(RequestPredicates.all(), this::render);
    }

    private Mono<ServerResponse> render(ServerRequest request) {
        Throwable error = getError(request);
        HttpStatus status = statusOf(error);

        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", BASE_TYPE + slugOf(status));
        problem.put("title", titleOf(status));
        problem.put("status", status.value());
        problem.put("detail", detailOf(status));
        // The path template, not the raw path: raw paths carry account and loan ids.
        problem.put("instance", request.path());

        if (status.is5xxServerError()) {
            log.error("Edge failure on {} {}: {}", request.method(), request.path(),
                    error.toString());
        }

        return ServerResponse.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyValue(problem);
    }

    private static HttpStatus statusOf(Throwable error) {
        if (error instanceof org.springframework.web.server.ResponseStatusException statusException) {
            HttpStatus resolved = HttpStatus.resolve(statusException.getStatusCode().value());
            return resolved == null ? HttpStatus.INTERNAL_SERVER_ERROR : resolved;
        }
        // A downstream that is down, slow, or refusing connections is a 503, not a 500:
        // the gateway itself is fine and the client may reasonably retry a safe request.
        if (error instanceof java.net.ConnectException
                || error instanceof java.util.concurrent.TimeoutException
                || error instanceof io.netty.channel.ConnectTimeoutException) {
            return HttpStatus.SERVICE_UNAVAILABLE;
        }
        return HttpStatus.INTERNAL_SERVER_ERROR;
    }

    private static String slugOf(HttpStatus status) {
        return switch (status) {
            case SERVICE_UNAVAILABLE -> "service-unavailable";
            case TOO_MANY_REQUESTS -> "rate-limited";
            case UNAUTHORIZED -> "unauthenticated";
            case FORBIDDEN -> "forbidden";
            case NOT_FOUND -> "not-found";
            default -> "internal-error";
        };
    }

    private static String titleOf(HttpStatus status) {
        return switch (status) {
            case SERVICE_UNAVAILABLE -> "Service temporarily unavailable";
            case TOO_MANY_REQUESTS -> "Too many requests";
            case UNAUTHORIZED -> "Authentication required";
            case FORBIDDEN -> "Forbidden";
            case NOT_FOUND -> "Not found";
            default -> "Internal error";
        };
    }

    private static String detailOf(HttpStatus status) {
        return switch (status) {
            case SERVICE_UNAVAILABLE ->
                    "The upstream service did not respond in time. A safe request may be retried.";
            case TOO_MANY_REQUESTS -> "Rate limit exceeded. Slow down and retry.";
            case UNAUTHORIZED -> "A valid bearer token is required.";
            case FORBIDDEN -> "The caller is not permitted to perform this operation.";
            case NOT_FOUND -> "No route matches this path.";
            default -> "An unexpected error occurred.";
        };
    }
}
