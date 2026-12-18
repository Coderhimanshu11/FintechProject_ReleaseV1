package com.fintech.platform.identity.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "users")
class UserEntity {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true, length = 50)
    private String username;

    @Column(nullable = false, unique = true, length = 255)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    /** Comma-joined Role names — bounded enum set, never queried by role (design §4). */
    @Column(nullable = false, length = 100)
    private String roles;

    @Column(name = "mfa_enabled", nullable = false)
    private boolean mfaEnabled;

    @Column(name = "totp_secret", length = 64)
    private String totpSecret;

    @Column(nullable = false, length = 16)
    private String status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected UserEntity() {
    }

    UserEntity(UUID id, String username, String email, String passwordHash, String roles,
               Instant createdAt) {
        this.id = id;
        this.username = username;
        this.email = email;
        this.passwordHash = passwordHash;
        this.roles = roles;
        this.mfaEnabled = false;
        this.status = "ACTIVE";
        this.createdAt = createdAt;
    }

    UUID getId() {
        return id;
    }

    String getUsername() {
        return username;
    }

    String getEmail() {
        return email;
    }

    String getPasswordHash() {
        return passwordHash;
    }

    String getRoles() {
        return roles;
    }

    boolean isMfaEnabled() {
        return mfaEnabled;
    }

    String getTotpSecret() {
        return totpSecret;
    }

    void setTotpSecret(String totpSecret) {
        this.totpSecret = totpSecret;
    }

    void enableMfa() {
        this.mfaEnabled = true;
    }
}

@Entity
@Table(name = "refresh_tokens")
class RefreshTokenEntity {

    @Id
    private UUID id;

    @Column(name = "family_id", nullable = false)
    private UUID familyId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(nullable = false, length = 16)
    private String status;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "rotated_at")
    private Instant rotatedAt;

    @Column(name = "replaced_by")
    private UUID replacedBy;

    protected RefreshTokenEntity() {
    }

    RefreshTokenEntity(UUID id, UUID familyId, UUID userId, String tokenHash,
                       Instant expiresAt, Instant createdAt) {
        this.id = id;
        this.familyId = familyId;
        this.userId = userId;
        this.tokenHash = tokenHash;
        this.status = "ACTIVE";
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
    }

    UUID getId() {
        return id;
    }

    UUID getFamilyId() {
        return familyId;
    }

    UUID getUserId() {
        return userId;
    }

    String getStatus() {
        return status;
    }

    Instant getExpiresAt() {
        return expiresAt;
    }

    void rotate(UUID replacedByTokenId, Instant now) {
        this.status = "ROTATED";
        this.replacedBy = replacedByTokenId;
        this.rotatedAt = now;
    }
}

@Entity
@Table(name = "recovery_codes")
class RecoveryCodeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "code_hash", nullable = false, length = 64)
    private String codeHash;

    @Column(nullable = false)
    private boolean used;

    protected RecoveryCodeEntity() {
    }

    RecoveryCodeEntity(UUID userId, String codeHash) {
        this.userId = userId;
        this.codeHash = codeHash;
        this.used = false;
    }
}
