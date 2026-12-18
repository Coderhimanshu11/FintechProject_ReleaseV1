-- Payment saga schema. Column rationale: docs/architecture/02-payment-service.md §4.

CREATE TABLE payments (
    id                     UUID PRIMARY KEY,
    client_idempotency_key VARCHAR(100) NOT NULL,
    type                   VARCHAR(16)  NOT NULL CHECK (type IN ('TRANSFER', 'DEPOSIT', 'WITHDRAWAL')),
    source_account_id      UUID,
    destination_account_id UUID,
    amount_minor           BIGINT       NOT NULL CHECK (amount_minor > 0),
    currency               VARCHAR(3)   NOT NULL,
    description            VARCHAR(255),
    status                 VARCHAR(20)  NOT NULL CHECK (status IN
        ('RECEIVED', 'RISK_APPROVED', 'LEDGER_PENDING', 'POSTED', 'COMPLETED', 'FAILED')),
    failure_reason         VARCHAR(64),
    ledger_entry_id        UUID,
    requested_by           VARCHAR(64)  NOT NULL,
    created_at             TIMESTAMPTZ  NOT NULL,
    updated_at             TIMESTAMPTZ  NOT NULL,
    version                BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_payment_client_key UNIQUE (client_idempotency_key)
);

-- Daily-limit sum scans this.
CREATE INDEX idx_payments_source_created ON payments (source_account_id, created_at);
-- Recovery scan: non-terminal payments by idle time.
CREATE INDEX idx_payments_status_updated ON payments (status, updated_at);
CREATE INDEX idx_payments_destination ON payments (destination_account_id);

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
