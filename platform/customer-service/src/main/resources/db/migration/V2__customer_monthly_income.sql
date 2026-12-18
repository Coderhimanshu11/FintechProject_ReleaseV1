-- Add declared monthly customer income in minor currency units.
-- Existing customers retain zero until their income is supplied.
ALTER TABLE customers
    ADD COLUMN monthly_income_minor BIGINT NOT NULL DEFAULT 0;

ALTER TABLE customers
    ADD CONSTRAINT chk_customers_monthly_income_minor_nonnegative
    CHECK (monthly_income_minor >= 0);