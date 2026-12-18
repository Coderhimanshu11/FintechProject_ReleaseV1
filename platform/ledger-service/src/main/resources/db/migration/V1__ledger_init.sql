-- Ledger schema. Column rationale: docs/architecture/01-ledger-service.md §4.
-- Immutability note: in production the application role is granted INSERT/SELECT only
-- on journal_entries and postings (no UPDATE/DELETE) — enforced below the application.

CREATE TABLE ledger_accounts (
    id             UUID PRIMARY KEY,
    account_number VARCHAR(34)  NOT NULL,
    owner_ref      VARCHAR(64)  NOT NULL,
    type           VARCHAR(16)  NOT NULL CHECK (type IN ('ASSET', 'LIABILITY', 'INCOME', 'EXPENSE', 'SUSPENSE')),
    currency       VARCHAR(3)   NOT NULL,
    status         VARCHAR(16)  NOT NULL CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED')),
    allow_negative BOOLEAN      NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_ledger_account_number UNIQUE (account_number)
);

CREATE TABLE journal_entries (
    id              UUID PRIMARY KEY,
    entry_ref       VARCHAR(64)  NOT NULL,
    idempotency_key VARCHAR(100),
    source_service  VARCHAR(32)  NOT NULL,
    description     VARCHAR(255),
    posted_at       TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_journal_entry_ref UNIQUE (entry_ref),
    CONSTRAINT uq_journal_idem UNIQUE (idempotency_key)
);

CREATE TABLE postings (
    id                      BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    journal_entry_id        UUID        NOT NULL REFERENCES journal_entries (id),
    account_id              UUID        NOT NULL REFERENCES ledger_accounts (id),
    direction               VARCHAR(1)  NOT NULL CHECK (direction IN ('D', 'C')),
    amount_minor            BIGINT      NOT NULL CHECK (amount_minor > 0),
    currency                VARCHAR(3)  NOT NULL,
    -- Running balance after this leg: makes idempotent replays exact and gives
    -- statements a running balance without recomputation.
    resulting_balance_minor BIGINT      NOT NULL,
    created_at              TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_postings_account ON postings (account_id, id);
CREATE INDEX idx_postings_journal ON postings (journal_entry_id);

CREATE TABLE account_balances (
    account_id    UUID PRIMARY KEY REFERENCES ledger_accounts (id),
    balance_minor BIGINT      NOT NULL,
    last_entry_id UUID,
    updated_at    TIMESTAMPTZ NOT NULL
);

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
-- Partial index: the relay only ever scans the unpublished backlog.
CREATE INDEX idx_outbox_backlog ON outbox (id) WHERE published_at IS NULL;
