-- Intelligence schema. Column rationale: docs/architecture/05-intelligence-service.md §5.

-- The read model the synchronous rules consult: one row per account, O(1) lookup.
CREATE TABLE account_features (
    account_id             UUID PRIMARY KEY,
    payments_last_hour     INT         NOT NULL DEFAULT 0,
    amount_last_hour_minor BIGINT      NOT NULL DEFAULT 0,
    payments_last_day      INT         NOT NULL DEFAULT 0,
    amount_last_day_minor  BIGINT      NOT NULL DEFAULT 0,
    window_hour_started_at TIMESTAMPTZ NOT NULL,
    window_day_started_at  TIMESTAMPTZ NOT NULL,
    lifetime_payments      BIGINT      NOT NULL DEFAULT 0,
    max_payment_minor      BIGINT      NOT NULL DEFAULT 0,
    updated_at             TIMESTAMPTZ NOT NULL
);

CREATE TABLE known_counterparties (
    account_id              UUID        NOT NULL,
    counterparty_account_id UUID        NOT NULL,
    first_seen_at           TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (account_id, counterparty_account_id)
);

-- The audit answer to "why was this blocked?", and the future training set.
CREATE TABLE risk_assessments (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    payment_id      UUID        NOT NULL,
    account_id      UUID        NOT NULL,
    amount_minor    BIGINT      NOT NULL,
    decision        VARCHAR(16) NOT NULL CHECK (decision IN ('APPROVE', 'REVIEW', 'REJECT')),
    score           INT         NOT NULL,
    triggered_rules JSONB       NOT NULL,
    latency_ms      BIGINT      NOT NULL,
    evaluated_at    TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_assessment_payment UNIQUE (payment_id)
);
CREATE INDEX idx_assessments_account ON risk_assessments (account_id, evaluated_at DESC);

-- Effectively-once consumption over an at-least-once broker.
CREATE TABLE processed_events (
    event_id     UUID PRIMARY KEY,
    consumer     VARCHAR(64) NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE anomaly_scores (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    payment_id  UUID        NOT NULL,
    account_id  UUID        NOT NULL,
    score       INT         NOT NULL,
    reason      VARCHAR(255),
    detected_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_anomaly_account ON anomaly_scores (account_id, detected_at DESC);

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
