# LedgerCore — Entity-Relationship (ER) Diagram

Matches Flyway `V1__init.sql` and standalone `sql/schema.sql` (MySQL 8.4 LTS, `DECIMAL(19,4)` INR, UTC timestamps).

```mermaid
erDiagram
    USERS {
        BIGINT id PK
        VARCHAR username UK
        VARCHAR email UK
        VARCHAR password_hash
        VARCHAR full_name
        ENUM role "CUSTOMER | ADMIN"
        BOOLEAN enabled
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    REFRESH_TOKENS {
        BIGINT id PK
        BIGINT user_id FK
        CHAR token_hash UK "SHA-256"
        CHAR family_id
        TIMESTAMP expires_at
        TIMESTAMP revoked_at
        BIGINT replaced_by_id FK
        TIMESTAMP created_at
    }

    ACCOUNTS {
        BIGINT id PK
        VARCHAR account_number UK
        BIGINT owner_user_id FK
        ENUM type "CHECKING | SAVINGS | SYSTEM_CASH"
        CHAR currency "INR"
        ENUM status "ACTIVE | FROZEN | CLOSED"
        DECIMAL balance "DECIMAL(19,4)"
        DECIMAL daily_limit "DECIMAL(19,4)"
        BIGINT version "Optimistic Lock"
        TIMESTAMP created_at
        TIMESTAMP updated_at
    }

    TRANSACTIONS {
        BIGINT id PK
        VARCHAR reference_id UK
        ENUM type "TRANSFER | DEPOSIT | WITHDRAWAL | REVERSAL"
        BIGINT reverses_transaction_id UK "Self FK (NULL)"
        BIGINT initiated_by FK
        VARCHAR description
        TIMESTAMP created_at
    }

    LEDGER_ENTRIES {
        BIGINT id PK
        BIGINT transaction_id FK
        BIGINT account_id FK
        ENUM direction "DEBIT | CREDIT"
        DECIMAL amount "DECIMAL(19,4) > 0"
        CHAR currency "INR"
        TIMESTAMP created_at
    }

    IDEMPOTENCY_KEYS {
        BIGINT id PK
        BIGINT user_id FK
        VARCHAR idempotency_key "UK(user_id, idempotency_key)"
        CHAR request_hash "SHA-256(method+path+payload)"
        INT http_status "NULL until commit"
        JSON response_body "NULL until commit"
        TIMESTAMP created_at
    }

    USERS ||--o{ REFRESH_TOKENS : "owns"
    REFRESH_TOKENS ||--o| REFRESH_TOKENS : "replaced_by"
    USERS ||--o{ ACCOUNTS : "owns"
    USERS ||--o{ TRANSACTIONS : "initiates"
    USERS ||--o{ IDEMPOTENCY_KEYS : "scopes"
    TRANSACTIONS ||--o| TRANSACTIONS : "reverses"
    TRANSACTIONS ||--|{ LEDGER_ENTRIES : "contains_balanced_legs"
    ACCOUNTS ||--o{ LEDGER_ENTRIES : "recorded_against"
```