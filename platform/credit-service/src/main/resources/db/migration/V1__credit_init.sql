-- Credit service schema.
--
-- The unique constraints in this file are not hygiene: they are the correctness
-- mechanism. Idempotency, single-disbursement, and once-per-day accrual are all
-- enforced here, in the database, because application code cannot be trusted to be
-- the only writer and schedulers cannot be trusted to run exactly once.
--
-- VARCHAR everywhere, never CHAR(n): Postgres reports CHAR(n) as `bpchar`, which
-- Hibernate's schema validation rejects against a VARCHAR mapping.

CREATE TABLE loan_applications (
    id                  UUID PRIMARY KEY,
    idempotency_key     VARCHAR(64)  NOT NULL,
    customer_id         UUID         NOT NULL,
    principal_minor     BIGINT       NOT NULL CHECK (principal_minor > 0),
    currency            VARCHAR(3)   NOT NULL,
    term_months         INT          NOT NULL CHECK (term_months BETWEEN 1 AND 480),
    -- Basis points as an integer. A DOUBLE rate would reintroduce exactly the
    -- floating-point error the minor-unit discipline exists to prevent.
    annual_rate_bp      INT          NOT NULL CHECK (annual_rate_bp >= 0),
    proposed_emi_minor  BIGINT       NOT NULL CHECK (proposed_emi_minor > 0),
    status              VARCHAR(24)  NOT NULL,
    decision_reason_code VARCHAR(64),
    decision_reason     VARCHAR(255),
    risk_score          INT,
    requested_by        VARCHAR(128) NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version             BIGINT       NOT NULL DEFAULT 0,
    -- The source of truth for client idempotency. Redis is only a fast path.
    CONSTRAINT uq_application_idem UNIQUE (idempotency_key)
);

CREATE INDEX idx_application_customer ON loan_applications (customer_id, created_at DESC);

CREATE TABLE loans (
    id                          UUID PRIMARY KEY,
    application_id              UUID         NOT NULL REFERENCES loan_applications (id),
    customer_id                 UUID         NOT NULL,
    disbursement_account_id     UUID         NOT NULL,
    principal_minor             BIGINT       NOT NULL CHECK (principal_minor > 0),
    currency                    VARCHAR(3)   NOT NULL,
    annual_rate_bp              INT          NOT NULL CHECK (annual_rate_bp >= 0),
    term_months                 INT          NOT NULL CHECK (term_months > 0),
    emi_minor                   BIGINT       NOT NULL CHECK (emi_minor > 0),
    outstanding_principal_minor BIGINT       NOT NULL CHECK (outstanding_principal_minor >= 0),
    status                      VARCHAR(24)  NOT NULL,
    -- Deterministic reference sent to the ledger. Stored so a re-drive after an
    -- unknown outcome replays the same entry instead of posting a second one.
    ledger_entry_ref            VARCHAR(64)  NOT NULL,
    ledger_entry_id             UUID,
    failure_reason              VARCHAR(255),
    disbursed_at                TIMESTAMPTZ,
    closed_at                   TIMESTAMPTZ,
    created_at                  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at                  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version                     BIGINT       NOT NULL DEFAULT 0,
    -- One loan per application, enforced by the database. Two concurrent disbursement
    -- requests cannot both create a loan, no matter how the application code races.
    CONSTRAINT uq_loan_application UNIQUE (application_id),
    CONSTRAINT uq_loan_entry_ref   UNIQUE (ledger_entry_ref)
);

CREATE INDEX idx_loan_customer ON loans (customer_id, created_at DESC);
-- The recovery job's only access path: parked loans, oldest first.
CREATE INDEX idx_loan_recovery ON loans (status, updated_at) WHERE status = 'DISBURSEMENT_PENDING';

CREATE TABLE installments (
    id               UUID PRIMARY KEY,
    loan_id          UUID        NOT NULL REFERENCES loans (id),
    sequence_no      INT         NOT NULL CHECK (sequence_no > 0),
    due_date         DATE        NOT NULL,
    principal_minor  BIGINT      NOT NULL CHECK (principal_minor > 0),
    interest_minor   BIGINT      NOT NULL CHECK (interest_minor >= 0),
    total_minor      BIGINT      NOT NULL CHECK (total_minor > 0),
    paid_minor       BIGINT      NOT NULL DEFAULT 0 CHECK (paid_minor >= 0),
    status           VARCHAR(16) NOT NULL,
    paid_at          TIMESTAMPTZ,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    version          BIGINT      NOT NULL DEFAULT 0,
    -- Makes double-generation of a schedule impossible rather than merely unlikely.
    CONSTRAINT uq_installment_sequence UNIQUE (loan_id, sequence_no),
    -- The parts must always equal the whole. Checked on every write, not just at birth.
    CONSTRAINT ck_installment_parts CHECK (total_minor = principal_minor + interest_minor),
    -- A customer can never be recorded as having paid more than they owe.
    CONSTRAINT ck_installment_not_overpaid CHECK (paid_minor <= total_minor)
);

-- The nightly sweep's access path; also serves "next payable installment".
CREATE INDEX idx_installment_sweep ON installments (status, due_date);
CREATE INDEX idx_installment_loan ON installments (loan_id, sequence_no);

CREATE TABLE repayments (
    id                UUID PRIMARY KEY,
    loan_id           UUID        NOT NULL REFERENCES loans (id),
    installment_id    UUID        NOT NULL REFERENCES installments (id),
    idempotency_key   VARCHAR(64) NOT NULL,
    amount_minor      BIGINT      NOT NULL CHECK (amount_minor > 0),
    source_account_id UUID        NOT NULL,
    ledger_entry_ref  VARCHAR(64) NOT NULL,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_repayment_idem UNIQUE (idempotency_key)
);

CREATE TABLE credit_lines (
    id             UUID PRIMARY KEY,
    customer_id    UUID        NOT NULL,
    limit_minor    BIGINT      NOT NULL CHECK (limit_minor > 0),
    -- Available credit is limit - drawn, computed on read. Storing it would create a
    -- third number that can disagree with the other two.
    drawn_minor    BIGINT      NOT NULL DEFAULT 0 CHECK (drawn_minor >= 0),
    daily_rate_bp  INT         NOT NULL CHECK (daily_rate_bp >= 0),
    currency       VARCHAR(3)  NOT NULL,
    status         VARCHAR(16) NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_line_within_limit CHECK (drawn_minor <= limit_minor)
);

CREATE INDEX idx_line_customer ON credit_lines (customer_id);

CREATE TABLE line_accruals (
    id             UUID PRIMARY KEY,
    line_id        UUID        NOT NULL REFERENCES credit_lines (id),
    accrual_date   DATE        NOT NULL,
    interest_minor BIGINT      NOT NULL CHECK (interest_minor >= 0),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- THE constraint that makes the accrual batch safe. Two pods, a crash mid-run, a
    -- manual rerun, a retried CronJob: all converge on one charge per line per day
    -- because the second insert loses. Correctness does not depend on the scheduler.
    CONSTRAINT uq_accrual_line_date UNIQUE (line_id, accrual_date)
);

CREATE TABLE cards (
    id            UUID PRIMARY KEY,
    line_id       UUID        NOT NULL REFERENCES credit_lines (id),
    customer_id   UUID        NOT NULL,
    -- The PAN is NEVER stored. Only an issuer token, plus the fragments a UI needs to
    -- render a card row. This is what keeps the whole platform out of PCI DSS scope.
    token         VARCHAR(64) NOT NULL,
    last_four     VARCHAR(4)  NOT NULL,
    bin           VARCHAR(8)  NOT NULL,
    status        VARCHAR(16) NOT NULL,
    expiry_month  INT         NOT NULL CHECK (expiry_month BETWEEN 1 AND 12),
    expiry_year   INT         NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_card_token UNIQUE (token)
);

CREATE INDEX idx_card_customer ON cards (customer_id);

-- Transactional outbox. The shape is dictated by the shared platform-outbox module and
-- must match it exactly: Hibernate validates this table at startup, so a divergence here
-- is a service that refuses to boot rather than one that loses events quietly.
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

-- Local projection of "may this customer borrow", built from customer-service events.
--
-- Credit deliberately does NOT call customer-service at decision time: that would make
-- credit's availability the product of customer-service's, and "is this customer KYC
-- verified" does not change second by second. Eventual consistency is the right trade
-- here, and it is stated explicitly rather than discovered during an outage (design §23).
CREATE TABLE customer_profiles (
    customer_id           UUID PRIMARY KEY,
    kyc_verified          BOOLEAN     NOT NULL DEFAULT FALSE,
    monthly_income_minor  BIGINT      NOT NULL DEFAULT 0 CHECK (monthly_income_minor >= 0),
    updated_at            TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Effectively-once consumption. Kafka delivers at least once, so the first delivery
-- claims the event id and every redelivery loses. Without this, a replayed KYC event is
-- harmless, but a replayed financial event would not be — the discipline is uniform.
CREATE TABLE processed_events (
    event_id     UUID PRIMARY KEY,
    consumer     VARCHAR(64) NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL
);
