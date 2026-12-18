-- One database per service: no shared database, enforced at the infrastructure level.
-- Credentials are per-service in production (K8s secrets); locally we accept one role.
CREATE DATABASE ledger_db;
CREATE DATABASE payment_db;
CREATE DATABASE identity_db;
CREATE DATABASE customer_db;
CREATE DATABASE credit_db;
CREATE DATABASE intel_db;
CREATE DATABASE notif_db;
