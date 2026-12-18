-- Identity schema. Column rationale: docs/architecture/03-identity-service.md §4.

CREATE TABLE users (
    id            UUID PRIMARY KEY,
    username      VARCHAR(50)  NOT NULL,
    email         VARCHAR(255) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    roles         VARCHAR(100) NOT NULL,
    mfa_enabled   BOOLEAN      NOT NULL DEFAULT FALSE,
    totp_secret   VARCHAR(64),
    status        VARCHAR(16)  NOT NULL CHECK (status IN ('ACTIVE', 'LOCKED')),
    created_at    TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_users_username UNIQUE (username),
    CONSTRAINT uq_users_email UNIQUE (email)
);

CREATE TABLE refresh_tokens (
    id          UUID PRIMARY KEY,
    family_id   UUID        NOT NULL,
    user_id     UUID        NOT NULL REFERENCES users (id),
    token_hash  VARCHAR(64) NOT NULL,
    status      VARCHAR(16) NOT NULL CHECK (status IN ('ACTIVE', 'ROTATED', 'REVOKED')),
    expires_at  TIMESTAMPTZ NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL,
    rotated_at  TIMESTAMPTZ,
    replaced_by UUID,
    CONSTRAINT uq_refresh_token_hash UNIQUE (token_hash)
);
CREATE INDEX idx_refresh_family ON refresh_tokens (family_id);

CREATE TABLE recovery_codes (
    id        BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id   UUID     NOT NULL REFERENCES users (id),
    code_hash VARCHAR(64) NOT NULL,
    used      BOOLEAN  NOT NULL DEFAULT FALSE
);
CREATE INDEX idx_recovery_user ON recovery_codes (user_id);
