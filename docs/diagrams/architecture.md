# LedgerCore — System Architecture Diagram

```mermaid
flowchart TB
    subgraph Client["Browser (React 19 + TypeScript + Vite)"]
        UI["Tailwind CSS v4 + shadcn/ui<br/>Customer & Admin Workspaces"]
        Query["TanStack Query & Table<br/>Recharts Cashflow Telemetry"]
        Money["decimal.js + Zod DECIMAL(19,4)<br/>StableIdempotencyKeyManager"]
        AuthClient["Axios Interceptor + Web Locks API<br/>navigator.locks('ledgercore-refresh')<br/>In-Memory Access JWT"]
        UI --> Query
        UI --> Money
        Query --> AuthClient
        Money --> AuthClient
    end

    subgraph Proxy["Same-Origin Reverse Proxy (Nginx 1.27 / Vite Dev Proxy)"]
        Nginx["Nginx SPA + Gzip + Security Headers<br/>/api/* & /actuator/health -> backend:8080"]
    end

    subgraph Backend["Spring Boot 4.1+ (Java 21 LTS)"]
        Filters["CorrelationIdFilter (X-Correlation-ID)<br/>Bucket4j RateLimitFilter (429 + Retry-After)<br/>Spring Security 7 + JwtAuthenticationFilter"]
        Controllers["REST Controllers (/api/v1/*)<br/>RFC 7807 GlobalExceptionHandler<br/>OpenAPI / Swagger UI & Actuator"]
        Facade["LedgerOperationFacade (Non-Transactional)<br/>Deadlock Retry (MySQL 1213) +<br/>REQUIRES_NEW Idempotency Recovery"]
        Services["Transactional Services (READ_COMMITTED)<br/>LedgerService • LedgerReversalService<br/>AccountService • AuthService<br/>DashboardStatsService • ReconciliationService"]
        Filters --> Controllers
        Controllers --> Facade
        Controllers --> Services
        Facade --> Services
    end

    subgraph DB["MySQL 8.4 LTS (InnoDB • UTC • Flyway)"]
        Tables["users • refresh_tokens • accounts<br/>transactions • ledger_entries • idempotency_keys<br/>Sorted SELECT ... FOR UPDATE Locking"]
    end

    AuthClient -->|"HTTPS / Same-Origin<br/>HttpOnly Refresh Cookie"| Nginx
    Nginx --> Filters
    Services -->|"Spring Data JPA<br/>ddl-auto=validate"| Tables
```