-- V3: richer domain model + audit timestamps on mutable aggregates.
--
--  * users        : phone_number, kyc_status, updated_at
--  * accounts     : account_type (SAVINGS/CURRENT/SYSTEM), nickname, updated_at
--  * loans, cards, beneficiaries, notifications : updated_at
--  * notifications: type (TRANSACTION/LOAN/CARD/SECURITY/SYSTEM)
--  * documents    : category becomes NOT NULL (enum DocumentCategory)
--  * audit_logs   : request_id for log correlation; action is now a closed enum

ALTER TABLE users         ADD COLUMN phone_number VARCHAR(20);
ALTER TABLE users         ADD COLUMN kyc_status   VARCHAR(20) NOT NULL DEFAULT 'NOT_STARTED';
ALTER TABLE users         ADD COLUMN updated_at   TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP;

ALTER TABLE accounts      ADD COLUMN account_type VARCHAR(20) NOT NULL DEFAULT 'SAVINGS';
ALTER TABLE accounts      ADD COLUMN nickname     VARCHAR(50);
ALTER TABLE accounts      ADD COLUMN updated_at   TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP;

ALTER TABLE loans         ADD COLUMN updated_at   TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP;
ALTER TABLE cards         ADD COLUMN updated_at   TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP;
ALTER TABLE beneficiaries ADD COLUMN updated_at   TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP;

ALTER TABLE notifications ADD COLUMN type         VARCHAR(20) NOT NULL DEFAULT 'SYSTEM';
ALTER TABLE notifications ADD COLUMN updated_at   TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP;

UPDATE documents SET category = 'OTHER' WHERE category IS NULL;
ALTER TABLE documents     ALTER COLUMN category SET NOT NULL;

ALTER TABLE audit_logs    ADD COLUMN request_id   VARCHAR(36);

-- Suspense accounts are system-owned, not customer products.
UPDATE accounts SET account_type = 'SYSTEM' WHERE account_number LIKE 'SYS-%';

-- Indexes for the queries the history and audit endpoints actually run.
CREATE INDEX idx_transactions_created     ON transactions (created_at DESC);
CREATE INDEX idx_journal_entries_txn_ref  ON journal_entries (transaction_reference);
CREATE INDEX idx_audit_logs_actor_created ON audit_logs (actor, created_at DESC);
