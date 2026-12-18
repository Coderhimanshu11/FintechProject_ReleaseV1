package org.example.fintech.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import org.example.fintech.model.IdempotencyKey;

public interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKey, Long> {

    Optional<IdempotencyKey> findByIdemKeyAndUserId(String idemKey, Long userId);
}
