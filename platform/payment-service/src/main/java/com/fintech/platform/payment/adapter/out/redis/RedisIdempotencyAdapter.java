package com.fintech.platform.payment.adapter.out.redis;

import com.fintech.platform.payment.application.port.out.IdempotencyCachePort;
import com.fintech.platform.payment.config.PaymentProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * Redis fast path for client idempotency. Every operation fails OPEN: if Redis is
 * down we lose latency (requests fall through to the DB unique constraint), never
 * correctness — money must not depend on a cache (review F7).
 */
@Component
class RedisIdempotencyAdapter implements IdempotencyCachePort {

    private static final Logger log = LoggerFactory.getLogger(RedisIdempotencyAdapter.class);
    private static final String KEY_PREFIX = "payment:idem:";

    private final StringRedisTemplate redis;
    private final Duration ttl;

    RedisIdempotencyAdapter(StringRedisTemplate redis, PaymentProperties properties) {
        this.redis = redis;
        this.ttl = Duration.ofHours(properties.idempotency().ttlHours());
    }

    @Override
    public Optional<UUID> lookup(String clientIdempotencyKey) {
        try {
            String value = redis.opsForValue().get(KEY_PREFIX + clientIdempotencyKey);
            return Optional.ofNullable(value).map(UUID::fromString);
        } catch (RuntimeException e) {
            log.debug("Idempotency cache lookup failed open: {}", e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void remember(String clientIdempotencyKey, UUID paymentId) {
        try {
            redis.opsForValue().set(KEY_PREFIX + clientIdempotencyKey, paymentId.toString(), ttl);
        } catch (RuntimeException e) {
            log.debug("Idempotency cache write failed open: {}", e.getMessage());
        }
    }
}
