package org.example.fintech.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.Optional;
import org.example.fintech.model.IdempotencyKey;
import org.example.fintech.repository.IdempotencyKeyRepository;

/**
 * Client-supplied Idempotency-Key support for money operations. Keys are scoped
 * per user; the (idem_key, user_id) unique constraint guarantees at most one
 * transaction per key even under concurrent retries.
 */
@Service
@RequiredArgsConstructor
public class IdempotencyService {

    private final IdempotencyKeyRepository repository;

    public Optional<Long> findTransactionId(String key, Long userId) {
        if (key == null || key.isBlank()) {
            return Optional.empty();
        }
        return repository.findByIdemKeyAndUserId(key, userId)
                .map(IdempotencyKey::getTransactionId);
    }

    public void register(String key, Long userId, Long transactionId) {
        if (key == null || key.isBlank()) {
            return;
        }
        repository.save(IdempotencyKey.builder()
                .idemKey(key)
                .userId(userId)
                .transactionId(transactionId)
                .build());
    }
}
