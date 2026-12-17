# LedgerCore — Banking Management System

A full-stack core banking and double-entry ledger engine built with **Spring Boot 4.1+ (Java 21)**, **MySQL 8.4 LTS (InnoDB + Flyway)**, and **React + TypeScript (Vite)**.

## Tech Stack

- **Backend:** Java 21 LTS, Spring Boot 4.1+, Maven, Spring Security 7, Spring Data JPA, Flyway, Bucket4j
- **Database:** MySQL 8.4 LTS (`mysql:8.4`, UTC storage, `DECIMAL(19,4)` INR monetary precision)
- **Frontend:** React, TypeScript (strict), Vite, Tailwind CSS, shadcn/ui, TanStack Query & Table, React Hook Form + Zod, `decimal.js`, Axios, Recharts
- **Testing & CI:** JUnit 5, Testcontainers (`mysql:8.4`), Vitest, Playwright, GitHub Actions
- **Deployment:** Docker Compose (MySQL 8.4 + Spring Boot API + Nginx SPA reverse proxy)

## Repository Structure

```text
ledgercore-banking-management-system/
├── .github/workflows/   # GitHub Actions CI workflows
├── backend/             # Spring Boot 4.1+ / Java 21 / Flyway / Testcontainers
├── frontend/            # React + TypeScript + Vite + Nginx
├── sql/                 # Standalone schema.sql (mirrors Flyway migrations)
├── postman/             # Postman collection & environment (zero secrets)
├── docs/                # Project report, presentation slides, UML/ER diagrams & screenshots
│   ├── diagrams/
│   └── screenshots/
├── docker-compose.yml   # Local & production container orchestration
└── .env.example         # Environment variable template
```

## Quick Start (Local Database)

1. Copy the environment template:
   ```powershell
   Copy-Item .env.example .env
   ```
2. Start MySQL 8.4 LTS via Docker Compose:
   ```powershell
   docker compose up -d mysql
   docker compose ps
   ```
3. Stop containers when not in use:
   ```powershell
   docker compose down
   ```

## Project Documentation & Artifacts

*(Populated progressively and finalized in Milestone 14)*

- Database Schema Script: `sql/schema.sql`
- Architecture, ER & UML Diagrams: `docs/diagrams/`
- Verification Screenshots: `docs/screenshots/`
- Project Report & Presentation Slides: `docs/`