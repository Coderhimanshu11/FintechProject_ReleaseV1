CREATE TABLE account_provisioning (
    provisioning_key VARCHAR(100) PRIMARY KEY,
    customer_id      UUID         NOT NULL,
    product_code     VARCHAR(32)  NOT NULL,
    account_id       UUID         REFERENCES ledger_accounts (id),
    created_at       TIMESTAMPTZ  NOT NULL,

    CONSTRAINT uq_account_provisioning_customer_product
        UNIQUE (customer_id, product_code),

    CONSTRAINT uq_account_provisioning_account
        UNIQUE (account_id)
);

CREATE INDEX idx_account_provisioning_customer
    ON account_provisioning (customer_id);
