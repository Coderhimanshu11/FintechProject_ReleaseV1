package com.fintech.platform.gateway.config;

import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;

/**
 * Emits problem+json for authentication and authorisation failures.
 *
 * <p>Spring Security's defaults write a bare 401/403 with an empty body, which breaks the
 * promise the rest of the platform keeps: one error shape everywhere. A client that has
 * to special-case "the gateway returns nothing, the services return problem+json" is
 * exactly the inconsistency a front door exists to remove.
 *
 * <p>These run inside the security filter chain, before routing, so they are reached on
 * paths the {@link ProblemDetailErrorHandler} never sees.
 */
@Component
class ProblemAuthenticationHandlers implements ServerAuthenticationEntryPoint,
        ServerAccessDeniedHandler {

    private static final String BASE_TYPE = "https://fintech.example/problems/";

    @Override
    public Mono<Void> commence(ServerWebExchange exchange,
                               org.springframework.security.core.AuthenticationException e) {
        // WWW-Authenticate distinguishes "no token" from "bad token" for clients that
        // need to decide between refreshing and re-logging-in.
        exchange.getResponse().getHeaders().set("WWW-Authenticate", "Bearer");
        return write(exchange, HttpStatus.UNAUTHORIZED, "unauthenticated",
                "Authentication required", "A valid bearer token is required.");
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange,
                             org.springframework.security.access.AccessDeniedException e) {
        return write(exchange, HttpStatus.FORBIDDEN, "forbidden", "Forbidden",
                "The caller is not permitted to access this path.");
    }

    private Mono<Void> write(ServerWebExchange exchange, HttpStatus status, String slug,
                             String title, String detail) {
        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);

        // Hand-built rather than serialised: no request data is echoed back, so there is
        // nothing here that could leak a token or an id from the path.
        String body = """
                {"type":"%s%s","title":"%s","status":%d,"detail":"%s"}"""
                .formatted(BASE_TYPE, slug, title, status.value(), detail);
        DataBuffer buffer = exchange.getResponse().bufferFactory()
                .wrap(body.getBytes(StandardCharsets.UTF_8));
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }
}
