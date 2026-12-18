package com.fintech.platform.identity.application.port.out;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Rotation ledger: raw tokens never stored — only SHA-256 hashes. */
public interface RefreshTokenStorePort {

    UUID insert(UUID familyId, UUID userId, String tokenHash, Instant expiresAt);

    Optional<StoredRefresh> findByHash(String tokenHash);

    void markRotated(UUID tokenId, UUID replacedBy, Instant now);

    void revokeFamily(UUID familyId, Instant now);

    enum Status {
        ACTIVE,
        ROTATED,
        REVOKED
    }

    record StoredRefresh(UUID id, UUID familyId, UUID userId, Status status, Instant expiresAt) {
    }
}
