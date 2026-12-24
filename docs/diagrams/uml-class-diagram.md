# LedgerCore — Core Domain & Service UML Class Diagram

```mermaid
classDiagram
    class User {
        -Long id
        -String username
        -String email
        -String passwordHash
        -String fullName
        -UserRole role
        -boolean enabled
    }

    class Account {
        -Long id
        -String accountNumber
        -User owner
        -AccountType type
        -String currency
        -AccountStatus status
        -BigDecimal balance
        -BigDecimal dailyLimit
        -Long version
        +credit(BigDecimal amount)
        +debit(BigDecimal amount)
        +freeze()
        +unfreeze()
        +close()
        +updateDailyLimit(BigDecimal limit)
    }

    class LedgerTransaction {
        -Long id
        -String referenceId
        -TransactionType type
        -LedgerTransaction reversesTransaction
        -User initiatedBy
        -String description
        -Instant createdAt
        +standard(...)
        +reversal(...)
    }

    class LedgerEntry {
        -Long id
        -LedgerTransaction transaction
        -Account account
        -EntryDirection direction
        -BigDecimal amount
        -String currency
        -Instant createdAt
        +debit(tx, account, amount)
        +credit(tx, account, amount)
    }

    class IdempotencyKey {
        -Long id
        -User user
        -String idempotencyKey
        -String requestHash
        -Integer httpStatus
        -String responseBody
        +complete(int status, String body)
        +isCompleted() boolean
    }

    class LedgerOperationFacade {
        <<Non-Transactional>>
        +deposit(principal, req, key)
        +withdraw(principal, req, key)
        +transfer(principal, req, key)
        +reverseTransaction(txId, principal, req, key)
    }

    class LedgerService {
        <<READ_COMMITTED>>
        +deposit(principal, req, key)
        +withdraw(principal, req, key)
        +transfer(principal, req, key)
        +getTransaction(txId, principal)
        +getAccountLedgerEntries(accId, principal, pageable)
    }

    class LedgerReversalService {
        <<READ_COMMITTED>>
        +reverseTransaction(txId, principal, req, key)
    }

    class IdempotencyService {
        +execute(user, key, op, payload, status, type, action)
        +findCommittedResponseInNewTransaction(userId, key, op, payload, type)
    }

    class LedgerReconciliationService {
        +reconcile() ReconciliationReportResponse
    }

    User "1" --> "*" Account : owns
    LedgerTransaction "1" --> "2..*" LedgerEntry : entries
    Account "1" --> "*" LedgerEntry : journal
    User "1" --> "*" IdempotencyKey : keys

    LedgerOperationFacade --> LedgerService : retries_deadlock
    LedgerOperationFacade --> LedgerReversalService : retries_deadlock
    LedgerOperationFacade --> IdempotencyService : REQUIRES_NEW_recovery
    LedgerService --> IdempotencyService : uses
    LedgerReversalService --> IdempotencyService : uses
    LedgerReconciliationService ..> Account : audits
    LedgerReconciliationService ..> LedgerEntry : verifies_zero_sum
```