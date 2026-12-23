# LedgerCore — Double-Entry Banking Management System

A full-stack core banking and double-entry ledger engine built with **Java 21**, **Spring Boot 4.1**, **MySQL 8.4 LTS**, **Flyway**, **React 19**, **TypeScript**, and **Docker Compose**.

LedgerCore models real-world financial integrity primitives: every balance change is backed by immutable double-entry postings (`DEBIT` / `CREDIT`), deadlock-free sorted pessimistic locks, single-transaction idempotency enforcement, compensating reversals, and real-time zero-sum reconciliation audited against MySQL 8.4.

---

## Core Engineering Highlights

* **Strict Double-Entry Accounting (`DECIMAL(19,4)` INR):** Every `DEPOSIT`, `WITHDRAWAL`, `TRANSFER`, and `REVERSAL` writes balanced `DEBIT` and `CREDIT` rows into an append-only `ledger_entries` journal alongside a `SYSTEM_CASH` vault account. Global ledger sum and global accounts sum stay mathematically at `₹0.0000`.
* **Deadlock-Free Concurrency Control:** Multi-account money movement acquires `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`) locks in deterministic ascending `account_id` order, preventing circular deadlocks and lost updates under parallel load.
* **Single-Transaction Idempotency:** All money-movement endpoints require an `Idempotency-Key` header. Retries with the same key and payload replay the original response (`Idempotency-Replayed: true`), while payload mismatches fail fast with `409 Conflict`.
* **Compensating Reversals & Audit Trail:** Ledger history is never mutated or deleted. Admin reversals post inverse compensating entries guarded by a database `UNIQUE` constraint on `reverses_transaction_id` to block double reversals.
* **Hardened Authentication & RBAC:** Short-lived JWT access tokens kept strictly in memory on the frontend, paired with `HttpOnly`, `SameSite=Strict` rotating refresh token cookies (`lc_refresh_token`) and role-based access control (`CUSTOMER` / `ADMIN`).
* **Real-Time Reconciliation Engine:** On-demand admin audit endpoint (`GET /api/v1/admin/ledger/reconciliation`) checks global ledger zero-sum, global account balance zero-sum, and compares every account's stored balance against the sum of its ledger entries.
* **RFC 7807 Problem Details:** Consistent `application/problem+json` error contracts across validation, security, concurrency, and domain business rules (`400`, `401`, `403`, `404`, `409`, `422`).
* **Real MySQL 8.4 Concurrency Proof:** Integration test suite runs against an actual **Testcontainers MySQL 8.4** instance, validating concurrent overdraft prevention, opposing-direction transfer deadlock freedom, parallel idempotency races, daily limit enforcement, and double-reversal blocking.

---

## System Architecture

```mermaid
flowchart LR
    Browser["Browser SPA<br/>React 19 + TypeScript"]
    Nginx["Nginx Reverse Proxy<br/>Container :80 -> Host :5173"]
    Backend["Spring Boot 4.1 API<br/>Java 21 / Spring Security / JPA<br/>Container :8080 -> Host :8081"]
    Flyway["Flyway Migrations<br/>Versioned SQL Schema"]
    MySQL[("MySQL 8.4 LTS<br/>InnoDB / Row Locks<br/>DECIMAL(19,4)")]

    Browser -->|"HTTPS/HTTP + HttpOnly Cookie"| Nginx
    Nginx -->|"Static Assets (/)"| Browser
    Nginx -->|"/api/* & /actuator/health"| Backend
    Backend -->|"Startup Schema Verification"| Flyway
    Flyway --> MySQL
    Backend -->|"SELECT ... FOR UPDATE + ACID Tx"| MySQL
```

### Atomic Double-Entry Transfer Flow

```mermaid
sequenceDiagram
    autonumber
    participant C as Client (React / Postman)
    participant API as LedgerController
    participant Svc as LedgerService (@Transactional)
    participant DB as MySQL 8.4 (InnoDB)

    C->>API: POST /api/v1/transfers (Bearer JWT + Idempotency-Key)
    API->>Svc: transfer(userId, request, idempotencyKey)
    Svc->>DB: Check idempotency_keys (key + payload hash)
    alt Replay with matching payload
        DB-->>Svc: Existing transaction snapshot
        Svc-->>C: 201 Created (Idempotency-Replayed: true)
    else New request
        Svc->>DB: SELECT * FROM accounts WHERE id IN (minId, maxId) ORDER BY id ASC FOR UPDATE
        Svc->>Svc: Validate ownership, ACTIVE status, balance >= amount, daily limit
        Svc->>DB: INSERT transactions (TRANSFER)
        Svc->>DB: INSERT ledger_entries (DEBIT source, CREDIT destination)
        Svc->>DB: UPDATE accounts SET balance = balance ± amount
        Svc->>DB: INSERT idempotency_keys (stored response)
        DB-->>Svc: COMMIT (All-or-Nothing)
        Svc-->>C: 201 Created (TransactionResponse + 2 balanced entries)
    end
```

---

## Tech Stack

| Layer | Technologies |
| :--- | :--- |
| **Backend** | Java 21, Spring Boot 4.1, Spring Web, Spring Data JPA (Hibernate), Spring Security, Bean Validation, Spring Actuator |
| **Database & Migrations** | MySQL 8.4 LTS (strict SQL mode, UTC), Flyway |
| **Frontend** | React 19, TypeScript, Vite 6, Custom CSS Design System, Nginx 1.27 |
| **Testing & QA** | JUnit 5, Spring Boot Test, Testcontainers (MySQL 8.4), Postman Automated E2E Suite (25 assertions) |
| **API Docs & DevOps** | OpenAPI 3.1 (`docs/openapi.yaml`), Multi-stage Dockerfiles, Docker Compose, GitHub Actions CI |

---

## Repository Structure

```text
ledgercore-banking-management-system/
├── backend/
│   ├── Dockerfile                      # Multi-stage Maven + Temurin 21 JRE (non-root)
│   ├── pom.xml
│   └── src/
│       ├── main/java/.../ledgercore/
│       │   ├── account/                # Account lifecycle, freeze/unfreeze, daily limits
│       │   ├── auth/                   # Register, login, HttpOnly cookie rotation, logout
│       │   ├── common/                 # RFC 7807 GlobalExceptionHandler & domain exceptions
│       │   ├── ledger/                 # Double-entry engine, idempotency, reversal, reconciliation
│       │   ├── security/               # JWT provider, filter chain, CORS, RBAC
│       │   └── user/                   # User domain, profile endpoints, bootstrap admin seeder
│       ├── main/resources/db/migration/# Flyway SQL migrations (MySQL 8.4)
│       └── test/                       # Unit + Testcontainers MySQL 8.4 concurrency tests
├── frontend/
│   ├── Dockerfile                      # Multi-stage Node 22 build + Nginx 1.27 runtime
│   ├── nginx.conf                      # Same-origin /api & /actuator reverse proxy + SPA fallback
│   └── src/
│       ├── api/httpClient.ts           # Typed API client with silent 401 cookie refresh
│       ├── context/AuthContext.tsx     # In-memory JWT + session restore
│       └── components/                 # AuthScreen, CustomerWorkspace, AdminWorkspace
├── docs/
│   ├── openapi.yaml                    # OpenAPI 3.1 contract (22 endpoints)
│   ├── postman/                        # Automated E2E Postman collection & local environment
│   └── screenshots/                    # CI, Postman, and dashboard captures
├── docker-compose.yml                  # Full-stack MySQL 8.4 + Backend + Nginx Frontend
└── .env.example                        # Environment template
```

---

## Quick Start

### Option 1: Full-Stack Docker Compose (Recommended — One Command)

**Prerequisites:** Docker Desktop (with Docker Compose v2).

1. **Clone the repository and create your local `.env`:**
   ```bash
   git clone https://github.com/biswajitsarkar-systems/ledgercore-banking-management-system.git
   cd ledgercore-banking-management-system
   cp .env.example .env
   ```
   *(On Windows PowerShell: `Copy-Item .env.example .env`)*

2. **Update `.env` secrets** (at minimum set a strong 32+ byte Base64 `JWT_SECRET`, `MYSQL_PASSWORD`, and `APP_BOOTSTRAP_ADMIN_PASSWORD`).

3. **Build and launch all 3 containers (`mysql`, `backend`, `frontend`):**
   ```bash
   docker compose up -d --build
   ```

4. **Verify health and open the app:**
   * **Web App (Customer & Admin UI):** `http://localhost:5173`
   * **Backend Health (via Nginx):** `http://localhost:5173/actuator/health`
   * **Direct Backend API:** `http://localhost:${SERVER_PORT}` *(default `8080`, or `8081` if configured in `.env`)*
   * Sign in with `APP_BOOTSTRAP_ADMIN_EMAIL` / `APP_BOOTSTRAP_ADMIN_PASSWORD` from `.env`, or register a new `CUSTOMER` account directly in the UI.

5. **Stop the stack (preserves MySQL volume):**
   ```bash
   docker compose down
   ```

---

### Option 2: Local Development Mode (Hot Reload)

**Prerequisites:** JDK 21+, Maven 3.9+, Node.js 20+, Docker Desktop (for MySQL 8.4).

1. **Start MySQL 8.4 only:**
   ```bash
   docker compose up -d mysql
   ```

2. **Start Spring Boot backend (Terminal 1):**
   ```bash
   mvn -f backend/pom.xml spring-boot:run
   ```

3. **Configure Vite proxy target if `SERVER_PORT` is not `8080` (e.g., `8081`):**
   ```powershell
   Set-Content -Path "frontend\.env.local" -Value "VITE_API_PROXY_TARGET=http://127.0.0.1:8081"
   ```

4. **Install dependencies and start Vite dev server (Terminal 2):**
   ```bash
   npm --prefix frontend install
   npm --prefix frontend run dev
   ```
   Open `http://localhost:5173`.

---

## API Overview

Full interactive schema: **[`docs/openapi.yaml`](docs/openapi.yaml)**

| Domain | Method | Endpoint | Access | Idempotency |
| :--- | :--- | :--- | :--- | :--- |
| **Health** | `GET` | `/actuator/health` | Public | — |
| **Auth** | `POST` | `/api/v1/auth/register` | Public | — |
| **Auth** | `POST` | `/api/v1/auth/login` | Public | — |
| **Auth** | `POST` | `/api/v1/auth/refresh` | Refresh Cookie | — |
| **Auth** | `POST` | `/api/v1/auth/logout` | Refresh Cookie | — |
| **Profile** | `GET` / `PATCH` | `/api/v1/users/me` | Authenticated | — |
| **Accounts** | `POST` / `GET` | `/api/v1/accounts` | Authenticated | — |
| **Accounts** | `GET` | `/api/v1/accounts/{accountId}` | Owner / Admin | — |
| **Accounts** | `POST` | `/api/v1/accounts/{accountId}/close` | Owner / Admin | — |
| **Ledger** | `POST` | `/api/v1/deposits` | `ADMIN` | Required |
| **Ledger** | `POST` | `/api/v1/withdrawals` | Owner / Admin | Required |
| **Ledger** | `POST` | `/api/v1/transfers` | Owner / Admin | Required |
| **Ledger** | `GET` | `/api/v1/transactions/{transactionId}` | Owner / Admin | — |
| **Ledger** | `GET` | `/api/v1/accounts/{accountId}/ledger-entries` | Owner / Admin | — |
| **Admin** | `GET` | `/api/v1/admin/accounts?status=...` | `ADMIN` | — |
| **Admin** | `POST` | `/api/v1/admin/accounts/{accountId}/freeze` | `ADMIN` | — |
| **Admin** | `POST` | `/api/v1/admin/accounts/{accountId}/unfreeze` | `ADMIN` | — |
| **Admin** | `PATCH` | `/api/v1/admin/accounts/{accountId}/daily-limit` | `ADMIN` | — |
| **Admin** | `POST` | `/api/v1/admin/transactions/{transactionId}/reverse` | `ADMIN` | Required |
| **Admin** | `GET` | `/api/v1/admin/ledger/reconciliation` | `ADMIN` | — |

---

## Verification & Testing

### 1. Backend Unit & MySQL 8.4 Concurrency Suite (Testcontainers)

Ensure Docker Desktop is running, then execute:

```bash
mvn -f backend/pom.xml test
```

Verified concurrency & integrity scenarios:
* Parallel overdraft attack on a single funded account (strict non-negative invariant)
* Simultaneous opposite-direction transfers (`A -> B` and `B -> A`) without InnoDB deadlocks
* Concurrent identical `Idempotency-Key` race producing exactly one ledger transaction
* Parallel outbound debits respecting the daily outbound limit
* Concurrent admin reversal race enforcing a single compensating transaction (`409 Conflict` for duplicates)
* Post-stress zero-sum reconciliation report returning `balanced: true` and zero discrepancies

### 2. Frontend Typecheck & Production Build

```bash
npm --prefix frontend run build
```

### 3. Automated Postman E2E Suite (25 Assertions)

1. Import [`docs/postman/ledgercore.postman_collection.json`](docs/postman/ledgercore.postman_collection.json) and [`docs/postman/ledgercore.local.postman_environment.json`](docs/postman/ledgercore.local.postman_environment.json) into Postman.
2. Select the **LedgerCore Local** environment and match `baseUrl`, `adminEmail`, and `adminPassword` to your `.env`.
3. Run the collection via **Collection Runner** to verify all 25 assertions covering auth, cookie refresh, RBAC `403`, deposits, idempotency replay, transfers, withdrawals, freeze guard, double-reversal `409`, account closure, and zero-sum reconciliation.

---

## Screenshots

### CI Build & Test Verification
![CI Green](docs/screenshots/01-ci-green.png)

### Postman Automated E2E Suite (25/25 Passing)
![Postman E2E Suite](docs/screenshots/02-postman-e2e.png)

### Customer Banking Workspace


### Admin Control Center & Live Reconciliation Audit

---

## Author

**Biswajit Sarkar** — Java Backend Engineer  
GitHub: [@biswajitsarkar-systems](https://github.com/biswajitsarkar-systems) · LinkedIn: [linkedin.com/in/biswajitsarkar-systems](https://www.linkedin.com/in/biswajitsarkar-systems)