-- ============================================================
-- LedgerCore - Banking Management System
-- Standalone Inspection SQL Schema (Mirrors Flyway V1__init.sql)
-- Target Database: MySQL 8.4 LTS (InnoDB, utf8mb4, UTC)
--
-- Note:
-- Application runtime manages schema changes strictly via Flyway
-- (spring.jpa.hibernate.ddl-auto=validate). Keep this file in sync
-- with backend/src/main/resources/db/migration/V*.sql.
--
-- Optional manual setup before executing:
--   CREATE DATABASE IF NOT EXISTS ledgercore
--     CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
--   USE ledgercore;
-- ============================================================

-- 1. users: Authentication, profile CRUD, and CUSTOMER / ADMIN RBAC
CREATE TABLE users (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    username      VARCHAR(50)  NOT NULL,
    email         VARCHAR(255) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    full_name     VARCHAR(120) NOT NULL,
    role          ENUM('CUSTOMER', 'ADMIN') NOT NULL DEFAULT 'CUSTOMER',
    enabled       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at    DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT pk_users PRIMARY KEY (id),
    CONSTRAINT uk_users_username UNIQUE (username),
    CONSTRAINT uk_users_email UNIQUE (email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 2. refresh_tokens: SHA-256 hashed opaque tokens for HttpOnly cookie rotation & reuse detection
CREATE TABLE refresh_tokens (
    id             BIGINT      NOT NULL AUTO_INCREMENT,
    user_id        BIGINT      NOT NULL,
    token_hash     CHAR(64)    NOT NULL,
    family_id      CHAR(36)    NOT NULL,
    expires_at     DATETIME(6) NOT NULL,
    revoked_at     DATETIME(6) NULL,
    replaced_by_id BIGINT      NULL,
    created_at     DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT pk_refresh_tokens PRIMARY KEY (id),
    CONSTRAINT uk_refresh_tokens_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_refresh_tokens_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT fk_refresh_tokens_replaced_by
        FOREIGN KEY (replaced_by_id) REFERENCES refresh_tokens (id) ON DELETE RESTRICT,
    INDEX idx_refresh_tokens_user_id (user_id),
    INDEX idx_refresh_tokens_family_id (family_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 3. accounts: INR accounts, lifecycle, optimistic version & pessimistic row-locking target
-- SYSTEM_CASH is explicitly exempted from the non-negative balance check.
CREATE TABLE accounts (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    account_number VARCHAR(32)   NOT NULL,
    owner_user_id  BIGINT        NOT NULL,
    type           ENUM('CHECKING', 'SAVINGS', 'SYSTEM_CASH') NOT NULL,
    currency       CHAR(3)       NOT NULL DEFAULT 'INR',
    status         ENUM('ACTIVE', 'FROZEN', 'CLOSED') NOT NULL DEFAULT 'ACTIVE',
    balance        DECIMAL(19,4) NOT NULL DEFAULT 0.0000,
    daily_limit    DECIMAL(19,4) NOT NULL DEFAULT 50000.0000,
    version        BIGINT        NOT NULL DEFAULT 0,
    created_at     DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at     DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT pk_accounts PRIMARY KEY (id),
    CONSTRAINT uk_accounts_account_number UNIQUE (account_number),
    CONSTRAINT fk_accounts_owner_user
        FOREIGN KEY (owner_user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT chk_accounts_currency_inr
        CHECK (currency = 'INR'),
    CONSTRAINT chk_accounts_balance_non_negative
        CHECK (type = 'SYSTEM_CASH' OR balance >= 0.0000),
    CONSTRAINT chk_accounts_daily_limit_non_negative
        CHECK (daily_limit >= 0.0000),
    INDEX idx_accounts_owner_user_id (owner_user_id),
    INDEX idx_accounts_type_status (type, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 4. transactions: Immutable business event header; UNIQUE(reverses_transaction_id) blocks double reversals
CREATE TABLE transactions (
    id                      BIGINT       NOT NULL AUTO_INCREMENT,
    reference_id            VARCHAR(64)  NOT NULL,
    type                    ENUM('TRANSFER', 'DEPOSIT', 'WITHDRAWAL', 'REVERSAL') NOT NULL,
    reverses_transaction_id BIGINT       NULL,
    initiated_by            BIGINT       NOT NULL,
    description             VARCHAR(255) NULL,
    created_at              DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT pk_transactions PRIMARY KEY (id),
    CONSTRAINT uk_transactions_reference_id UNIQUE (reference_id),
    CONSTRAINT uk_transactions_reverses_transaction_id UNIQUE (reverses_transaction_id),
    CONSTRAINT fk_transactions_reverses
        FOREIGN KEY (reverses_transaction_id) REFERENCES transactions (id) ON DELETE RESTRICT,
    CONSTRAINT fk_transactions_initiated_by
        FOREIGN KEY (initiated_by) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT chk_transactions_reversal_link
        CHECK (
            (type = 'REVERSAL' AND reverses_transaction_id IS NOT NULL)
            OR (type <> 'REVERSAL' AND reverses_transaction_id IS NULL)
        ),
    INDEX idx_transactions_initiated_by_created_at (initiated_by, created_at),
    INDEX idx_transactions_type_created_at (type, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 5. ledger_entries: Append-only double-entry journal (CREDIT = +amount, DEBIT = -amount)
-- Global signed sum across all rows must equal 0.0000.
CREATE TABLE ledger_entries (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    transaction_id BIGINT        NOT NULL,
    account_id     BIGINT        NOT NULL,
    direction      ENUM('DEBIT', 'CREDIT') NOT NULL,
    amount         DECIMAL(19,4) NOT NULL,
    currency       CHAR(3)       NOT NULL DEFAULT 'INR',
    created_at     DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT pk_ledger_entries PRIMARY KEY (id),
    CONSTRAINT fk_ledger_entries_transaction
        FOREIGN KEY (transaction_id) REFERENCES transactions (id) ON DELETE RESTRICT,
    CONSTRAINT fk_ledger_entries_account
        FOREIGN KEY (account_id) REFERENCES accounts (id) ON DELETE RESTRICT,
    CONSTRAINT chk_ledger_entries_amount_positive
        CHECK (amount > 0.0000),
    CONSTRAINT chk_ledger_entries_currency_inr
        CHECK (currency = 'INR'),
    INDEX idx_ledger_entries_transaction_id (transaction_id),
    INDEX idx_ledger_entries_account_direction_created (account_id, direction, created_at),
    INDEX idx_ledger_entries_created_at (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 6. idempotency_keys: Crash-safe single-transaction idempotency
-- http_status and response_body remain nullable until right before commit.
CREATE TABLE idempotency_keys (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    user_id         BIGINT       NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash    CHAR(64)     NOT NULL,
    http_status     INT          NULL,
    response_body   JSON         NULL,
    created_at      DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT pk_idempotency_keys PRIMARY KEY (id),
    CONSTRAINT uk_idempotency_keys_user_key UNIQUE (user_id, idempotency_key),
    CONSTRAINT fk_idempotency_keys_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT,
    INDEX idx_idempotency_keys_created_at (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ============================================================
-- Seed: Non-loginable system vault owner + SYSTEM_CASH account
-- ============================================================
INSERT INTO users (username, email, password_hash, full_name, role, enabled)
VALUES ('system', 'system@ledgercore.internal', '!DISABLED_SYSTEM_ACCOUNT!', 'LedgerCore System Vault', 'ADMIN', FALSE);

INSERT INTO accounts (account_number, owner_user_id, type, currency, status, balance, daily_limit, version)
SELECT 'SYS-INR-CASH-0001', u.id, 'SYSTEM_CASH', 'INR', 'ACTIVE', 0.0000, 0.0000, 0
FROM users u
WHERE u.username = 'system';

-- ============================================================
-- Append-Only Immutability Guards on ledger_entries (Flyway V2)
-- ============================================================
CREATE TRIGGER trg_ledger_entries_no_update
BEFORE UPDATE ON ledger_entries
FOR EACH ROW
    SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT = 'ledger_entries is append-only; UPDATE is prohibited.';

CREATE TRIGGER trg_ledger_entries_no_delete
BEFORE DELETE ON ledger_entries
FOR EACH ROW
    SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT = 'ledger_entries is append-only; DELETE is prohibited.';