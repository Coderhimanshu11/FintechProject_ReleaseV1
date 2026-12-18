-- Notification service schema.
--
-- The unique constraint on (event_id, channel, recipient_id) is the single most
-- important line in this file. Notification is the one place where at-least-once
-- delivery becomes user-visible harm: a duplicated ledger event is invisible, a
-- duplicated "your account was debited" text at 3 a.m. is a support call. Kafka
-- redelivery, a retried consumer, and two pods all converge on one message because
-- the database refuses the second insert.

CREATE TABLE notifications (
    id                  UUID PRIMARY KEY,
    event_id            UUID         NOT NULL,
    recipient_id        UUID         NOT NULL,
    channel             VARCHAR(16)  NOT NULL,
    -- TRANSACTIONAL / SECURITY / MARKETING. Drives suppression: SECURITY can never be
    -- switched off, because an attacker would otherwise silence the alarm first.
    category            VARCHAR(24)  NOT NULL,
    template_key        VARCHAR(64)  NOT NULL,
    -- Stored so a re-render years later reproduces what the customer actually saw.
    template_version    INT          NOT NULL,
    status              VARCHAR(16)  NOT NULL,
    attempts            INT          NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    next_attempt_at     TIMESTAMPTZ,
    provider_message_id VARCHAR(128),
    failure_reason      VARCHAR(255),
    suppression_reason  VARCHAR(64),
    rendered_subject    VARCHAR(255),
    -- The rendered body is retained ONLY while delivery is outstanding, so a retry or an
    -- operator redrive can resend it. It is nulled the moment the message is accepted or
    -- suppressed, leaving just the hash: the audit question is "what did we send", which
    -- the hash plus the pinned template version answers without a permanent PII store.
    body                TEXT,
    -- A hash, never the body. The body is PII; the hash proves what was sent without
    -- turning this table into the platform's largest PII store.
    body_hash           VARCHAR(64)  NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    sent_at             TIMESTAMPTZ,
    read_at             TIMESTAMPTZ,
    version             BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_notification_dedup UNIQUE (event_id, channel, recipient_id)
);

-- The retry sweep's only access path.
CREATE INDEX idx_notification_retry ON notifications (status, next_attempt_at)
    WHERE status IN ('PENDING', 'FAILED');
-- The in-app inbox.
CREATE INDEX idx_notification_inbox ON notifications (recipient_id, created_at DESC);

CREATE TABLE preferences (
    customer_id       UUID        NOT NULL,
    channel           VARCHAR(16) NOT NULL,
    category          VARCHAR(24) NOT NULL,
    enabled           BOOLEAN     NOT NULL DEFAULT TRUE,
    -- Local hours 0-23. NULL means no quiet window.
    quiet_hours_start SMALLINT CHECK (quiet_hours_start BETWEEN 0 AND 23),
    quiet_hours_end   SMALLINT CHECK (quiet_hours_end BETWEEN 0 AND 23),
    -- Quiet hours without a timezone would be evaluated in server time, which wakes
    -- half the customer base.
    timezone          VARCHAR(64) NOT NULL DEFAULT 'UTC',
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (customer_id, channel, category),
    -- Enforced in the database as well as the API: a mandatory notice must survive a
    -- bad migration or a direct UPDATE, not just a well-behaved caller.
    CONSTRAINT ck_security_not_disableable
        CHECK (category <> 'SECURITY' OR enabled = TRUE)
);

CREATE TABLE templates (
    template_key VARCHAR(64) NOT NULL,
    version      INT         NOT NULL,
    channel      VARCHAR(16) NOT NULL,
    locale       VARCHAR(8)  NOT NULL DEFAULT 'en',
    subject      VARCHAR(255),
    body         TEXT        NOT NULL,
    category     VARCHAR(24) NOT NULL,
    active       BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- A template is superseded, never edited in place. Editing would make the stored
    -- template_version on old notifications point at text that was never sent.
    PRIMARY KEY (template_key, version, channel, locale)
);

CREATE UNIQUE INDEX uq_template_active ON templates (template_key, channel, locale)
    WHERE active;

-- Effectively-once consumption over an at-least-once transport.
CREATE TABLE processed_events (
    event_id     UUID PRIMARY KEY,
    consumer     VARCHAR(64) NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL
);

-- Transactional outbox. Shape dictated by the shared platform-outbox module and
-- validated by Hibernate at startup, so any divergence refuses to boot.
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

-- Seed templates. Versioned from the start so the "never edit in place" rule has
-- somewhere to begin.
INSERT INTO templates (template_key, version, channel, locale, subject, body, category) VALUES
('payment.completed', 1, 'EMAIL', 'en',
 'Payment of {{amount}} completed',
 'Your payment of {{amount}} {{currency}} has completed successfully.', 'TRANSACTIONAL'),
('payment.failed', 1, 'EMAIL', 'en',
 'Payment could not be completed',
 'Your payment of {{amount}} {{currency}} could not be completed. Reason: {{reason}}.', 'TRANSACTIONAL'),
('credit.loan.approved', 1, 'EMAIL', 'en',
 'Your loan application was approved',
 'Good news: your application for {{amount}} {{currency}} over {{termMonths}} months was approved.', 'TRANSACTIONAL'),
('credit.loan.rejected', 1, 'EMAIL', 'en',
 'About your loan application',
 'We were unable to approve your application. Reason: {{reason}}.', 'TRANSACTIONAL'),
('credit.loan.disbursed', 1, 'EMAIL', 'en',
 'Your loan has been disbursed',
 '{{amount}} {{currency}} has been credited to your account. Your monthly instalment is {{emi}}.', 'TRANSACTIONAL'),
('credit.installment.due', 1, 'EMAIL', 'en',
 'Instalment {{sequenceNo}} is due',
 'Instalment {{sequenceNo}} of {{amount}} {{currency}} is due on {{dueDate}}.', 'TRANSACTIONAL'),
('credit.loan.overdue', 1, 'EMAIL', 'en',
 'Overdue instalment',
 'Instalment {{sequenceNo}} of {{amount}} {{currency}} is overdue.', 'TRANSACTIONAL'),
('identity.token.reuse', 1, 'EMAIL', 'en',
 'Security alert: unusual sign-in activity',
 'We detected reuse of a sign-in token on your account and signed out all sessions. If this was not you, change your password immediately.', 'SECURITY'),
('customer.kyc.approved', 1, 'EMAIL', 'en',
 'Identity verification complete',
 'Your identity verification is complete. Your account is now fully active.', 'TRANSACTIONAL');
