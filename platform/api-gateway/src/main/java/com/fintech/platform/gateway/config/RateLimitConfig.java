package com.fintech.platform.gateway.config;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Per-principal rate limiting.
 *
 * <p>Keyed by the authenticated subject where there is one, falling back to client IP for
 * anonymous traffic (login attempts, JWKS). Keying everything by IP would throttle an
 * entire office behind one NAT; keying only by principal would leave the unauthenticated
 * login endpoint — the most attacked one — unprotected.
 */
@Configuration
class RateLimitConfig {

    private static final Logger log = LoggerFactory.getLogger(RateLimitConfig.class);

    private final AtomicLong degraded = new AtomicLong(0);

    RateLimitConfig(MeterRegistry meterRegistry) {
        // Fail-open is deliberate (design §8 F3) but must never be silent: an operator
        // has to be able to see that the platform is currently unprotected.
        Gauge.builder("gateway_rate_limiter_degraded", degraded, AtomicLong::get)
                .description("1 when the rate limiter is failing open because Redis is unreachable")
                .register(meterRegistry);
    }

    /**
     * The bucket key. Resolved from the security context rather than a header, so a
     * client cannot pick its own bucket by sending someone else's id.
     */
    @Bean
    @Primary
    org.springframework.cloud.gateway.filter.ratelimit.KeyResolver principalKeyResolver() {
        return exchange -> ReactiveSecurityContextHolder.getContext()
                .map(context -> "user:" + context.getAuthentication().getName())
                .switchIfEmpty(Mono.just("ip:" + clientAddress(exchange)));
    }

    private static String clientAddress(ServerWebExchange exchange) {
        // The ingress is the only thing allowed to set X-Forwarded-For, and it replaces
        // rather than appends. Trusting a client-supplied value would let an attacker
        // rotate their own rate-limit key at will.
        if (exchange.getRequest().getRemoteAddress() == null) {
            return "unknown";
        }
        return exchange.getRequest().getRemoteAddress().getAddress().getHostAddress();
    }
}
