<div align="center">

# 🏦 LedgerCore

### Every rupee has two sides. Both are recorded. Neither can be edited.

**A full-stack core banking and double-entry ledger engine**

[![CI](https://github.com/biswajitsarkar-systems/ledgercore-banking-management-system/actions/workflows/ci.yml/badge.svg)](https://github.com/biswajitsarkar-systems/ledgercore-banking-management-system/actions/workflows/ci.yml)
![Java](https://img.shields.io/badge/Java-21_LTS-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-4.1-6DB33F?logo=springboot&logoColor=white)
![MySQL](https://img.shields.io/badge/MySQL-8.4_LTS-4479A1?logo=mysql&logoColor=white)
![React](https://img.shields.io/badge/React-19-61DAFB?logo=react&logoColor=black)
![TypeScript](https://img.shields.io/badge/TypeScript-strict-3178C6?logo=typescript&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-Compose-2496ED?logo=docker&logoColor=white)

[**🚀 Quick Start**](#-quick-start) · [**🛡️ Guarantees**](#-six-guarantees) · [**🗺️ Architecture**](#-architecture) · [**📸 Screenshots**](#-screenshots) · [**🔌 API**](#-api)

</div>

---

## 📒 The Idea in 10 Seconds

A ₹500 transfer is not just "minus here, plus there". It is a permanent pair of journal entries:

| Account | Entry | Amount |
| :--- | :---: | ---: |
| Sender | 🔴 `DEBIT` | ₹500.0000 |
| Receiver | 🟢 `CREDIT` | ₹500.0000 |
| **Net difference** | ⚖️ | **₹0.0000** |

> [!IMPORTANT]
> Ledger rows are **append-only**. MySQL triggers reject `UPDATE` and `DELETE`. Mistakes are fixed with a compensating reversal, never by rewriting history.

---

## 🛡️ Six Guarantees

<table>
<tr>
<td width="50%" valign="top">

### ⚖️ Balanced Books
Deposits, withdrawals, transfers and reversals write matching `DEBIT` / `CREDIT` rows in `DECIMAL(19,4)` INR, paired with a `SYSTEM_CASH` vault where needed. Global sums stay at `₹0.0000`.

</td>
<td width="50%" valign="top">

### 🔒 Deadlock-Free Locking
`SELECT ... FOR UPDATE` in ascending `account_id` order at `READ_COMMITTED`. InnoDB `1213` retries happen outside `@Transactional`.

</td>
</tr>
<tr>
<td valign="top">

### 🔁 Safe Retries
`Idempotency-Key` + SHA-256 request hash, in the same transaction as the money. Same payload replays the response; a changed payload gets `409`.

</td>
<td valign="top">

### ↩️ Audited Reversals
Admin-only inverse entries. No double reversal, no reversing a reversal. Allowed from `FROZEN` accounts; `409` if the beneficiary lacks balance.

</td>
</tr>
<tr>
<td valign="top">

### 🕛 IST Daily Limits
Timestamps stored in UTC. Outbound limits (transfers + withdrawals) follow `Asia/Kolkata` midnight, checked after locking the sender row.

</td>
<td valign="top">

### 🔐 Hardened Access
In-memory JWT, rotating `HttpOnly; SameSite=Strict` refresh cookie, Web Locks tab coordination, RBAC, and Bucket4j rate limiting with IP-spoofing protection.

</td>
</tr>
</table>

> [!NOTE]
> **Proven on real MySQL 8.4** with Testcontainers: 100-thread bidirectional transfers (`50 A→B` + `50 B→A`), overdraft prevention, atomic daily limits, same-key idempotency recovery, reversal races and trigger rejection.

Admins can deposit, freeze, set limits and reverse. **Only the account owner** can transfer or withdraw. Startup fails on weak or placeholder secrets, and health details are visible to `ADMIN` only.

---

## 🗺️ Architecture

```mermaid
flowchart LR
    B["🖥️ React 19 SPA"] -->|"same-origin + HttpOnly cookie"| N["🚪 Nginx<br/>:5173 → :80"]
    N -->|"/api/* and /actuator/health"| S["⚙️ Spring Boot API<br/>:8080"]
    S -->|"ACID tx + row locks"| D[("🗄️ MySQL 8.4")]
    S -->|"startup migration"| F["📜 Flyway"]
    F --> D

    classDef ui fill:#dbeafe,stroke:#2563eb,color:#111
    classDef app fill:#dcfce7,stroke:#16a34a,color:#111
    classDef db fill:#fef3c7,stroke:#d97706,color:#111
    class B,N ui
    class S,F app
    class D db
```

### 💸 Journey of a Transfer

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant API as LedgerController
    participant F as OperationFacade
    participant S as LedgerService
    participant DB as MySQL

    C->>API: POST /api/v1/transfers + Idempotency-Key
    API->>F: transfer()
    F->>S: fresh transaction (deadlock retry)
    S->>DB: check idempotency key + request hash
    alt Same request seen before
        DB-->>S: saved response
        S-->>C: 201 (Idempotency-Replayed: true)
    else New request
        S->>DB: lock both accounts in id order
        S->>S: owner, status, IST limit, balance
        S->>DB: transaction + DEBIT/CREDIT + balances
        S->>DB: save response
        DB-->>S: COMMIT
        S-->>C: 201 Created
    end
```

More diagrams (ER, UML): [`docs/diagrams/`](docs/diagrams/)

---

## 🧭 Evaluator Quick-Map

| Looking for… | Go to |
| :--- | :--- |
| ⚙️ Engine & locking | `backend/src/main/java/.../ledger/service/LedgerService.java`, `LedgerOperationFacade.java` |
| 🔁 Idempotency & reversals | `.../ledger/service/IdempotencyService.java`, `LedgerReversalService.java` |
| ⚖️ Reconciliation | `.../ledger/service/LedgerReconciliationService.java` |
| 🔐 Security | `.../security/SecurityConfig.java`, `JwtService.java`, `RateLimitFilter.java` |
| 🗄️ Schema & triggers | `backend/src/main/resources/db/migration/`, `sql/schema.sql` |
| 🧵 Concurrency proof | `backend/src/test/java/.../integration/LedgerConcurrencyIntegrationTest.java` |
| 🖥️ Token refresh & proxy | `frontend/src/api/axiosClient.ts`, `frontend/src/context/AuthContext.tsx`, `frontend/nginx.conf` |
| 🧪 Frontend tests | `frontend/src/**/*.test.ts`, `frontend/e2e/banking-flow.spec.ts` |
| 📘 API spec & diagrams | `docs/openapi.yaml`, `docs/diagrams/` |
| 📄 Project report | [`docs/LedgerCore-Project-Report.pdf`](docs/LedgerCore-Project-Report.pdf)|       |
| 📊 Presentation deck| [`docs/LedgerCore-Presentation.pptx`](docs/LedgerCore-Presentation.pptx)|
| 📮 Postman suite | `postman/` |
| 🔄 CI pipeline | `.github/workflows/ci.yml` |

---

## 🧰 Tech Stack

| Layer | Tools |
| :--- | :--- |
| **Backend** | Java 21, Spring Boot 4.1, Spring Security 7, Spring Data JPA, Bean Validation, Actuator, Bucket4j |
| **Database** | MySQL 8.4 LTS (strict mode, UTC), Flyway |
| **Frontend** | React 19, TypeScript, Vite, Tailwind CSS v4, shadcn/ui, TanStack Query & Table, React Hook Form + Zod, decimal.js, Axios, Recharts, Nginx |
| **Testing** | JUnit 5, Mockito, Testcontainers, Vitest, Playwright, Postman |
| **DevOps** | OpenAPI 3.1, multi-stage Docker, Docker Compose, GitHub Actions |

---

## 🚀 Quick Start

**You need:** Docker Desktop with Compose v2.

**1️⃣ Clone**
```powershell
git clone https://github.com/biswajitsarkar-systems/ledgercore-banking-management-system.git
cd ledgercore-banking-management-system
Copy-Item .env.example .env
```

**2️⃣ Set secrets** in `.env`: `JWT_SECRET`, `APP_BOOTSTRAP_ADMIN_PASSWORD`, `MYSQL_PASSWORD`. Generate a JWT secret:
```powershell
$b = New-Object byte[] 32
[System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b)
[Convert]::ToBase64String($b)
```

> [!WARNING]
> The backend will not start if `JWT_SECRET` or the admin password is blank, too short, or contains `replace_with`, `change_me` or `changeme`.

**3️⃣ Launch**
```powershell
docker compose up --build -d
docker compose ps
```

**4️⃣ Open**
- 🌐 App: `http://localhost:5173`
- 💚 Health: `http://localhost:5173/actuator/health`
- 👤 Sign in with `APP_BOOTSTRAP_ADMIN_EMAIL` and `APP_BOOTSTRAP_ADMIN_PASSWORD`, or register as a customer.

**Stop** (data is kept): `docker compose down`

<details>
<summary><b>🔥 Local development with hot reload</b></summary>

Needs JDK 21+, Maven 3.9+, Node.js 22 LTS and Docker Desktop.

```powershell
docker compose up -d mysql
mvn -f backend\pom.xml spring-boot:run
# in a second terminal
npm --prefix frontend install
npm --prefix frontend run dev
```

</details>

---

## 📸 Screenshots

<table>
<tr>
<td width="50%" align="center"><img src="docs/screenshots/03-customer-workspace.png" alt="Customer workspace"/><br/><b>👤 Customer Workspace</b></td>
<td width="50%" align="center"><img src="docs/screenshots/04-admin-console.png" alt="Admin console"/><br/><b>🛠️ Admin Control Center</b></td>
</tr>
<tr>
<td align="center"><img src="docs/screenshots/01-ci-green.png" alt="CI pipeline passing"/><br/><b>✅ 4-Job CI Pipeline</b></td>
<td align="center"><img src="docs/screenshots/02-postman-e2e.png" alt="Postman suite passing"/><br/><b>📮 Postman E2E: 25/25</b></td>
</tr>
</table>

---

## 🔌 API

Full contract: [`docs/openapi.yaml`](docs/openapi.yaml) · 🔑 = `Idempotency-Key` required

<details>
<summary><b>👤 Auth, profile and health</b></summary>

| Endpoint | Access |
| :--- | :--- |
| `POST /api/v1/auth/register` | Public (always `CUSTOMER`) |
| `POST /api/v1/auth/login` | Public, rate-limited |
| `POST /api/v1/auth/refresh` | Refresh cookie |
| `POST /api/v1/auth/logout` | Refresh cookie |
| `GET` / `PATCH /api/v1/users/me` | Authenticated |
| `GET /actuator/health` | Public; components for `ADMIN` |

</details>

<details>
<summary><b>💰 Accounts and money movement</b></summary>

| Endpoint | Access |
| :--- | :--- |
| `POST` / `GET /api/v1/accounts` | Authenticated |
| `GET /api/v1/accounts/{accountId}` | Owner / `ADMIN` |
| `POST /api/v1/accounts/{accountId}/close` | Owner (zero balance) / `ADMIN` |
| 🔑 `POST /api/v1/deposits` | `ADMIN` |
| 🔑 `POST /api/v1/withdrawals` | Owner only |
| 🔑 `POST /api/v1/transfers` | Owner only, rate-limited |
| `GET /api/v1/transactions` | Own; all for `ADMIN` |
| `GET /api/v1/transactions/{transactionId}` | Participant / `ADMIN` |
| `GET /api/v1/accounts/{accountId}/ledger-entries` | Owner / `ADMIN` |
| `GET /api/v1/dashboard/stats` | Authenticated |

</details>

<details>
<summary><b>🛠️ Admin only</b></summary>

| Endpoint | Purpose |
| :--- | :--- |
| `GET /api/v1/admin/accounts?status=...` | List accounts |
| `POST /api/v1/admin/accounts/{accountId}/freeze` | Freeze |
| `POST /api/v1/admin/accounts/{accountId}/unfreeze` | Unfreeze |
| `PATCH /api/v1/admin/accounts/{accountId}/daily-limit` | Change limit |
| 🔑 `POST /api/v1/admin/transactions/{transactionId}/reverse` | Reverse |
| `GET /api/v1/admin/ledger/reconciliation` | Reconcile |

</details>

---

## 🧪 Testing: 4 Layers

| Layer | What it checks | Command |
| :--- | :--- | :--- |
| 1️⃣ **Unit** (JUnit 5, Mockito) | Invariants, secrets, rate limits, owner rules, idempotency, reversals | `mvn -f backend\pom.xml clean verify` |
| 2️⃣ **Integration** (MySQL 8.4) | Concurrency, limits, races, triggers | `mvn -f backend\pom.xml test "-Dtest.excludedGroups=" "-Dgroups=integration"` |
| 3️⃣ **Frontend** (Vitest) | Decimal precision, Zod rules, idempotency keys | `npm --prefix frontend run test` |
| 4️⃣ **UI E2E** (Playwright, mocked API) | Login → Transfer → Ledger drawer | `npm --prefix frontend run test:e2e` |
| 5️⃣**Live E2E** (Postman) | 25 assertions on the running stack | Collection Runner with files in `postman/` |

---

## 🤔 Why It's Built This Way

<details>
<summary><b>Why cache balances if there is a journal?</b></summary>

Balance reads stay `O(1)` and the journal keeps the full audit trail. Both update in one locked transaction, and admin reconciliation checks for drift.
</details>

<details>
<summary><b>Why pessimistic locking?</b></summary>

With heavy contention on the same accounts, ordered row locks serialize cleanly and avoid optimistic-retry storms.
</details>

<details>
<summary><b>Why database triggers?</b></summary>

They protect the ledger even from direct SQL. Trade-off: with binary logging, migration needs `--log-bin-trust-function-creators=1` or `SUPER`.
</details>

<details>
<summary><b>Why one transaction for idempotency?</b></summary>

A crash rolls everything back, so no key stays stuck "in progress". Colliding duplicates read the committed response in a `REQUIRES_NEW` transaction.
</details>

<details>
<summary><b>Why can't admins move customer money?</b></summary>

Separation of duties. Admins govern accounts and issue audited reversals, but cannot transfer or withdraw customer funds.
</details>

<details>
<summary><b>Why in-memory rate limiting?</b></summary>

No Redis needed on a single node; returns `429` with `Retry-After`. Multiple instances would need a shared store.
</details>

<details>
<summary><b>Why an Nginx same-origin proxy?</b></summary>

It keeps `SameSite=Strict` cookies first-party. An internet deployment needs HTTPS for `Secure` cookies and the Web Locks API.
</details>

---

<details>
<summary><b>📁 Repository structure</b></summary>

```text
ledgercore-banking-management-system/
├── .github/workflows/ci.yml   # Unit, Integration, Frontend + Playwright, Docker
├── docker-compose.yml         # MySQL + backend + frontend
├── .env.example
├── sql/schema.sql
├── postman/                   # Collection + environment
├── docs/                      # openapi.yaml, diagrams/, screenshots/
├── backend/                   # account, auth, common, config, ledger, security, user
└── frontend/                  # React SPA, nginx.conf, e2e/
```

</details>

---

<div align="center">

## 👨‍💻 Author

**Biswajit Sarkar** · Java Backend Engineer

[![GitHub](https://img.shields.io/badge/GitHub-biswajitsarkar--systems-181717?logo=github)](https://github.com/biswajitsarkar-systems)
[![LinkedIn](https://img.shields.io/badge/LinkedIn-Connect-0A66C2)](https://www.linkedin.com/in/biswajitsarkar-systems)

⭐ **If LedgerCore helped you, consider giving it a star!**

</div>