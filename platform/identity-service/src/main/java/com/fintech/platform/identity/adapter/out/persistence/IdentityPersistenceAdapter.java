package com.fintech.platform.identity.adapter.out.persistence;

import com.fintech.platform.commons.id.Uuids;
import com.fintech.platform.identity.application.port.out.RecoveryCodeStorePort;
import com.fintech.platform.identity.application.port.out.RefreshTokenStorePort;
import com.fintech.platform.identity.application.port.out.UserStorePort;
import com.fintech.platform.identity.domain.model.Role;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
class IdentityPersistenceAdapter
        implements UserStorePort, RefreshTokenStorePort, RecoveryCodeStorePort {

    private final UserJpaRepository users;
    private final RefreshTokenJpaRepository refreshTokens;
    private final RecoveryCodeJpaRepository recoveryCodes;
    private final Clock clock;

    IdentityPersistenceAdapter(UserJpaRepository users, RefreshTokenJpaRepository refreshTokens,
                               RecoveryCodeJpaRepository recoveryCodes, Clock clock) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.recoveryCodes = recoveryCodes;
        this.clock = clock;
    }

    // --- UserStorePort ---

    @Override
    @Transactional
    public UserRecord create(String username, String email, String passwordHash, Set<Role> roles) {
        String joined = roles.stream().map(Role::name).sorted().collect(Collectors.joining(","));
        try {
            return toRecord(users.saveAndFlush(new UserEntity(Uuids.v7(), username, email,
                    passwordHash, joined, clock.instant())));
        } catch (DataIntegrityViolationException e) {
            String cause = String.valueOf(e.getMostSpecificCause());
            String field = cause.contains("uq_users_email") ? "email" : "username";
            throw new DuplicateUserException(field + " already registered");
        }
    }

    @Override
    public Optional<UserRecord> findByUsername(String username) {
        return users.findByUsername(username).map(IdentityPersistenceAdapter::toRecord);
    }

    @Override
    public Optional<UserRecord> findById(UUID userId) {
        return users.findById(userId).map(IdentityPersistenceAdapter::toRecord);
    }

    @Override
    @Transactional
    public void setTotpSecret(UUID userId, String base32Secret) {
        users.findById(userId).ifPresent(user -> user.setTotpSecret(base32Secret));
    }

    @Override
    @Transactional
    public void enableMfa(UUID userId) {
        users.findById(userId).ifPresent(UserEntity::enableMfa);
    }

    // --- RefreshTokenStorePort ---

    @Override
    @Transactional
    public UUID insert(UUID familyId, UUID userId, String tokenHash, Instant expiresAt) {
        RefreshTokenEntity entity = new RefreshTokenEntity(Uuids.v7(), familyId, userId,
                tokenHash, expiresAt, clock.instant());
        return refreshTokens.save(entity).getId();
    }

    @Override
    public Optional<StoredRefresh> findByHash(String tokenHash) {
        return refreshTokens.findByTokenHash(tokenHash).map(e -> new StoredRefresh(
                e.getId(), e.getFamilyId(), e.getUserId(),
                Status.valueOf(e.getStatus()), e.getExpiresAt()));
    }

    @Override
    @Transactional
    public void markRotated(UUID tokenId, UUID replacedBy, Instant now) {
        refreshTokens.findById(tokenId).ifPresent(e -> e.rotate(replacedBy, now));
    }

    /**
     * Runs in its own transaction: reuse detection revokes the family and then throws
     * {@code TokenReuseException} to the caller. Under the caller's transaction that
     * rollback would silently undo the revocation — the attacker's replay would be
     * rejected while the stolen session stayed alive. Revocation must be durable
     * independently of the request outcome.
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void revokeFamily(UUID familyId, Instant now) {
        refreshTokens.revokeFamily(familyId, now);
    }

    // --- RecoveryCodeStorePort ---

    @Override
    @Transactional
    public void replaceAll(UUID userId, List<String> codeHashes) {
        recoveryCodes.deleteAllForUser(userId);
        recoveryCodes.saveAll(codeHashes.stream()
                .map(hash -> new RecoveryCodeEntity(userId, hash))
                .toList());
    }

    @Override
    @Transactional
    public boolean consume(UUID userId, String codeHash) {
        return recoveryCodes.consume(userId, codeHash) == 1;
    }

    private static UserRecord toRecord(UserEntity e) {
        Set<Role> roles = Arrays.stream(e.getRoles().split(","))
                .map(Role::valueOf)
                .collect(Collectors.toSet());
        return new UserRecord(e.getId(), e.getUsername(), e.getEmail(), e.getPasswordHash(),
                roles, e.isMfaEnabled(), e.getTotpSecret());
    }
}
