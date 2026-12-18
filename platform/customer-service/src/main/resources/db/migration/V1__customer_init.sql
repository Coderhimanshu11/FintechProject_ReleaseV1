-- Customer & KYC schema. Column rationale: docs/architecture/04-customer-service.md §4.
-- PII lives here: production adds column-level encryption and a retention policy that
-- outlives the customer record (regulatory hold), so deletion is a workflow, not a DELETE.

CREATE TABLE customers (
    id                   UUID PRIMARY KEY,
    user_id              UUID         NOT NULL,
    full_name            VARCHAR(120) NOT NULL,
    date_of_birth        DATE         NOT NULL,
    phone                VARCHAR(32)  NOT NULL,
    address_line         VARCHAR(255) NOT NULL,
    city                 VARCHAR(80)  NOT NULL,
    postal_code          VARCHAR(16)  NOT NULL,
    country_code         VARCHAR(2)   NOT NULL,
    kyc_status           VARCHAR(20)  NOT NULL CHECK (kyc_status IN
        ('NOT_STARTED', 'PENDING_REVIEW', 'VERIFIED', 'REJECTED')),
    kyc_rejection_reason VARCHAR(255),
    kyc_decided_at       TIMESTAMPTZ,
    kyc_decided_by       VARCHAR(64),
    created_at           TIMESTAMPTZ  NOT NULL,
    updated_at           TIMESTAMPTZ  NOT NULL,
    version              BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_customers_user UNIQUE (user_id)
);

-- Review queue: oldest pending first.
CREATE INDEX idx_customers_kyc_status ON customers (kyc_status, updated_at);

CREATE TABLE kyc_documents (
    id           UUID PRIMARY KEY,
    customer_id  UUID         NOT NULL REFERENCES customers (id),
    type         VARCHAR(24)  NOT NULL CHECK (type IN ('ID_PROOF', 'ADDRESS_PROOF', 'INCOME_PROOF')),
    storage_key  VARCHAR(512) NOT NULL,
    content_type VARCHAR(100),
    size_bytes   BIGINT       NOT NULL DEFAULT 0,
    status       VARCHAR(20)  NOT NULL CHECK (status IN ('PENDING_UPLOAD', 'UPLOADED')),
    created_at   TIMESTAMPTZ  NOT NULL,
    uploaded_at  TIMESTAMPTZ,
    CONSTRAINT uq_documents_storage_key UNIQUE (storage_key)
);
CREATE INDEX idx_documents_customer ON kyc_documents (customer_id);

CREATE TABLE outbox (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    aggregate_id  VARCHAR(64) NOT NULL,
    event_type    VARCHAR(64) NOT NULL,
    event_version INT         NOT NULL,
    payload       JSONB       NOT NULL,
    attempts      INT         NOT NULL DEFAULT 0,
    occurred_at   TIMESTAMPTZ NOT NULL,
    published_at  TIMESTAMPTZ,
    dead_lettered BOOLEAN     NOT NULL DEFAULT FALSE
);
CREATE INDEX idx_outbox_backlog ON outbox (id) WHERE published_at IS NULL;
