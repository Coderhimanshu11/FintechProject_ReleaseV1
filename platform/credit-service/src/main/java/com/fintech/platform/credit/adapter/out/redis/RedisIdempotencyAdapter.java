package com.fintech.platform.credit.adapter.out.redis;

import com.fintech.platform.credit.application.port.out.IdempotencyCachePort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * Redis fast path for client idempotency.
 *
 * <p>Every operation fails OPEN. If Redis is down the request falls through to the
 * database unique constraint, which is the actual source of truth — so cache loss costs
 * latency, never correctness. Money must never depend on a cache being up (review F7).
 */
@Component
class RedisIdempotencyAdapter implements IdempotencyCachePort {

    private static final Logger log = LoggerFactory.getLogger(RedisIdempotencyAdapter.class);
    private static final String KEY_PREFIX = "credit:idem:";

    private final StringRedisTemplate redis;
    private final Duration ttl;

    RedisIdempotencyAdapter(StringRedisTemplate redis,
                            @Value("${credit.idempotency.ttl-hours:24}") long ttlHours) {
        this.redis = redis;
        this.ttl = Duration.ofHours(ttlHours);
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
    public void remember(String clientIdempotencyKey, UUID aggregateId) {
        try {
            redis.opsForValue().set(KEY_PREFIX + clientIdempotencyKey, aggregateId.toString(), ttl);
        } catch (RuntimeException e) {
            log.debug("Idempotency cache write failed open: {}", e.getMessage());
        }
    }
}
