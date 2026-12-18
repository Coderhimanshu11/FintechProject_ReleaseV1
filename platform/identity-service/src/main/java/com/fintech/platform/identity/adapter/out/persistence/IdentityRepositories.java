package com.fintech.platform.identity.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

interface UserJpaRepository extends JpaRepository<UserEntity, UUID> {

    Optional<UserEntity> findByUsername(String username);
}

interface RefreshTokenJpaRepository extends JpaRepository<RefreshTokenEntity, UUID> {

    Optional<RefreshTokenEntity> findByTokenHash(String tokenHash);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update RefreshTokenEntity t
            set t.status = 'REVOKED', t.rotatedAt = :now
            where t.familyId = :familyId and t.status <> 'REVOKED'
            """)
    int revokeFamily(@Param("familyId") UUID familyId, @Param("now") Instant now);
}

interface RecoveryCodeJpaRepository extends JpaRepository<RecoveryCodeEntity, Long> {

    @Modifying
    @Query("delete from RecoveryCodeEntity c where c.userId = :userId")
    void deleteAllForUser(@Param("userId") UUID userId);

    /** Single-use burn: CAS on used=false — a replayed recovery code updates 0 rows. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update RecoveryCodeEntity c set c.used = true
            where c.userId = :userId and c.codeHash = :codeHash and c.used = false
            """)
    int consume(@Param("userId") UUID userId, @Param("codeHash") String codeHash);
}
