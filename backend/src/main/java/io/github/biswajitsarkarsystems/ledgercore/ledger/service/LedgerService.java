package io.github.biswajitsarkarsystems.ledgercore.ledger.service;

import io.github.biswajitsarkarsystems.ledgercore.account.domain.Account;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountType;
import io.github.biswajitsarkarsystems.ledgercore.account.repository.AccountRepository;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.BusinessRuleException;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.ResourceNotFoundException;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.UnauthorizedException;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.EntryDirection;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.LedgerEntry;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.LedgerTransaction;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.TransactionType;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.AccountLedgerEntryResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.DepositRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.TransactionResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.TransferRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.WithdrawalRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.LedgerEntryRepository;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.LedgerTransactionRepository;
import io.github.biswajitsarkarsystems.ledgercore.ledger.service.IdempotencyService.IdempotentResult;
import io.github.biswajitsarkarsystems.ledgercore.security.AuthenticatedUser;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import io.github.biswajitsarkarsystems.ledgercore.user.repository.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LedgerService {

    public static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Kolkata");
    public static final String OP_DEPOSIT = "POST /api/v1/deposits";
    public static final String OP_WITHDRAWAL = "POST /api/v1/withdrawals";
    public static final String OP_TRANSFER = "POST /api/v1/transfers";

    private static final List<TransactionType> DAILY_OUTBOUND_TYPES =
            List.of(TransactionType.WITHDRAWAL, TransactionType.TRANSFER);

    private final AccountRepository accountRepository;
    private final UserRepository userRepository;
    private final LedgerTransactionRepository transactionRepository;
    private final LedgerEntryRepository entryRepository;
    private final IdempotencyService idempotencyService;
    private final Clock clock;

    @Autowired
    public LedgerService(
            AccountRepository accountRepository,
            UserRepository userRepository,
            LedgerTransactionRepository transactionRepository,
            LedgerEntryRepository entryRepository,
            IdempotencyService idempotencyService) {
        this(
                accountRepository,
                userRepository,
                transactionRepository,
                entryRepository,
                idempotencyService,
                Clock.systemUTC());
    }

    LedgerService(
            AccountRepository accountRepository,
            UserRepository userRepository,
            LedgerTransactionRepository transactionRepository,
            LedgerEntryRepository entryRepository,
            IdempotencyService idempotencyService,
            Clock clock) {
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.transactionRepository = transactionRepository;
        this.entryRepository = entryRepository;
        this.idempotencyService = idempotencyService;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public IdempotentResult<TransactionResponse> deposit(
            AuthenticatedUser principal,
            DepositRequest request,
            String idempotencyKey) {
        if (request == null || request.accountId() == null) {
            throw new IllegalArgumentException("Target account ID is required.");
        }
        BigDecimal amount = normalizePositiveAmount(request.amount());
        User initiator = loadActiveUser(principal.id());

        return idempotencyService.execute(
                initiator,
                idempotencyKey,
                OP_DEPOSIT,
                request,
                HttpStatus.CREATED.value(),
                TransactionResponse.class,
                () -> executeDeposit(initiator, request.accountId(), amount, request.description()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public IdempotentResult<TransactionResponse> withdraw(
            AuthenticatedUser principal,
            WithdrawalRequest request,
            String idempotencyKey) {
        if (request == null || request.accountId() == null) {
            throw new IllegalArgumentException("Source account ID is required.");
        }
        BigDecimal amount = normalizePositiveAmount(request.amount());
        User initiator = loadActiveUser(principal.id());

        return idempotencyService.execute(
                initiator,
                idempotencyKey,
                OP_WITHDRAWAL,
                request,
                HttpStatus.CREATED.value(),
                TransactionResponse.class,
                () -> executeWithdrawal(principal, initiator, request.accountId(), amount, request.description()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public IdempotentResult<TransactionResponse> transfer(
            AuthenticatedUser principal,
            TransferRequest request,
            String idempotencyKey) {
        if (request == null || request.sourceAccountId() == null || request.destinationAccountId() == null) {
            throw new IllegalArgumentException("Source and destination account IDs are required.");
        }
        if (request.sourceAccountId().equals(request.destinationAccountId())) {
            throw new IllegalArgumentException("Source and destination accounts must be different.");
        }
        BigDecimal amount = normalizePositiveAmount(request.amount());
        User initiator = loadActiveUser(principal.id());

        return idempotencyService.execute(
                initiator,
                idempotencyKey,
                OP_TRANSFER,
                request,
                HttpStatus.CREATED.value(),
                TransactionResponse.class,
                () -> executeTransfer(
                        principal,
                        initiator,
                        request.sourceAccountId(),
                        request.destinationAccountId(),
                        amount,
                        request.description()));
    }

    @Transactional(readOnly = true)
    public TransactionResponse getTransaction(Long transactionId, AuthenticatedUser principal) {
        LedgerTransaction tx = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found."));

        List<LedgerEntry> entries = entryRepository.findAllByTransactionIdWithAccount(transactionId);
        if (principal.role() != UserRole.ADMIN) {
            boolean ownsParticipantAccount = entries.stream()
                    .anyMatch(e -> e.getAccount().getOwner().getId().equals(principal.id()));
            if (!ownsParticipantAccount) {
                throw new ResourceNotFoundException("Transaction not found.");
            }
        }

        return TransactionResponse.from(tx, entries);
    }

    @Transactional(readOnly = true)
    public Page<AccountLedgerEntryResponse> getAccountLedgerEntries(
            Long accountId,
            AuthenticatedUser principal,
            Pageable pageable) {
        Account account = principal.role() == UserRole.ADMIN
                ? accountRepository.findById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found."))
                : accountRepository.findByIdAndOwnerId(accountId, principal.id())
                .orElseThrow(() -> new ResourceNotFoundException("Account not found."));

        return entryRepository.findPageByAccountId(account.getId(), pageable)
                .map(AccountLedgerEntryResponse::from);
    }

    private TransactionResponse executeDeposit(
            User initiator,
            Long targetAccountId,
            BigDecimal amount,
            String description) {
        Long systemCashId = findSystemCashAccountId();
        if (systemCashId.equals(targetAccountId)) {
            throw new BusinessRuleException("Cannot deposit directly into SYSTEM_CASH account.");
        }

        Map<Long, Account> locked = lockTwoAccountsInOrder(systemCashId, targetAccountId);
        Account systemCash = requireLocked(locked, systemCashId, "SYSTEM_CASH account not found.");
        Account targetAccount = requireLocked(locked, targetAccountId, "Target account not found.");

        validateOperationalCustomerAccount(targetAccount, "Target account");

        systemCash.debit(amount);
        targetAccount.credit(amount);

        LedgerTransaction tx = transactionRepository.save(LedgerTransaction.standard(
                generateReference("DEP"),
                TransactionType.DEPOSIT,
                initiator,
                description));

        List<LedgerEntry> entries = entryRepository.saveAll(List.of(
                LedgerEntry.debit(tx, systemCash, amount),
                LedgerEntry.credit(tx, targetAccount, amount)));

        accountRepository.saveAll(List.of(systemCash, targetAccount));
        return TransactionResponse.from(tx, entries);
    }

    private TransactionResponse executeWithdrawal(
            AuthenticatedUser principal,
            User initiator,
            Long sourceAccountId,
            BigDecimal amount,
            String description) {
        Long systemCashId = findSystemCashAccountId();
        if (systemCashId.equals(sourceAccountId)) {
            throw new BusinessRuleException("Cannot withdraw directly from SYSTEM_CASH account.");
        }

        Map<Long, Account> locked = lockTwoAccountsInOrder(sourceAccountId, systemCashId);
        Account sourceAccount = requireLocked(locked, sourceAccountId, "Source account not found.");
        Account systemCash = requireLocked(locked, systemCashId, "SYSTEM_CASH account not found.");

        enforceOwnershipOrAdmin(sourceAccount, principal);
        validateOperationalCustomerAccount(sourceAccount, "Source account");
        enforceDailyOutboundLimit(sourceAccount, amount);

        debitOrThrowBusinessRule(sourceAccount, amount);
        systemCash.credit(amount);

        LedgerTransaction tx = transactionRepository.save(LedgerTransaction.standard(
                generateReference("WDR"),
                TransactionType.WITHDRAWAL,
                initiator,
                description));

        List<LedgerEntry> entries = entryRepository.saveAll(List.of(
                LedgerEntry.debit(tx, sourceAccount, amount),
                LedgerEntry.credit(tx, systemCash, amount)));

        accountRepository.saveAll(List.of(sourceAccount, systemCash));
        return TransactionResponse.from(tx, entries);
    }

    private TransactionResponse executeTransfer(
            AuthenticatedUser principal,
            User initiator,
            Long sourceAccountId,
            Long destinationAccountId,
            BigDecimal amount,
            String description) {
        Map<Long, Account> locked = lockTwoAccountsInOrder(sourceAccountId, destinationAccountId);
        Account sourceAccount = requireLocked(locked, sourceAccountId, "Source account not found.");
        Account destinationAccount = requireLocked(locked, destinationAccountId, "Destination account not found.");

        enforceOwnershipOrAdmin(sourceAccount, principal);
        validateOperationalCustomerAccount(sourceAccount, "Source account");
        validateOperationalCustomerAccount(destinationAccount, "Destination account");
        enforceDailyOutboundLimit(sourceAccount, amount);

        debitOrThrowBusinessRule(sourceAccount, amount);
        destinationAccount.credit(amount);

        LedgerTransaction tx = transactionRepository.save(LedgerTransaction.standard(
                generateReference("TRF"),
                TransactionType.TRANSFER,
                initiator,
                description));

        List<LedgerEntry> entries = entryRepository.saveAll(List.of(
                LedgerEntry.debit(tx, sourceAccount, amount),
                LedgerEntry.credit(tx, destinationAccount, amount)));

        accountRepository.saveAll(List.of(sourceAccount, destinationAccount));
        return TransactionResponse.from(tx, entries);
    }

    private Map<Long, Account> lockTwoAccountsInOrder(Long firstId, Long secondId) {
        List<Long> sortedIds = firstId.compareTo(secondId) <= 0
                ? List.of(firstId, secondId)
                : List.of(secondId, firstId);
        return accountRepository.findLockedAllByIdInOrderByIdAsc(sortedIds)
                .stream()
                .collect(Collectors.toMap(Account::getId, Function.identity()));
    }

    private Account requireLocked(Map<Long, Account> lockedAccounts, Long id, String notFoundMessage) {
        Account account = lockedAccounts.get(id);
        if (account == null) {
            throw new ResourceNotFoundException(notFoundMessage);
        }
        return account;
    }

    private Long findSystemCashAccountId() {
        return accountRepository.findIdByType(AccountType.SYSTEM_CASH)
                .orElseThrow(() -> new IllegalStateException("SYSTEM_CASH account is missing from database."));
    }

    private User loadActiveUser(Long userId) {
        return userRepository.findById(userId)
                .filter(User::isEnabled)
                .orElseThrow(() -> new UnauthorizedException("Authenticated user account was not found or disabled."));
    }

    private void enforceOwnershipOrAdmin(Account account, AuthenticatedUser principal) {
        if (principal.role() != UserRole.ADMIN && !account.getOwner().getId().equals(principal.id())) {
            throw new ResourceNotFoundException("Source account not found.");
        }
    }

    private void validateOperationalCustomerAccount(Account account, String label) {
        if (account.isSystemCash()) {
            throw new BusinessRuleException(label + " cannot be SYSTEM_CASH.");
        }
        if (!account.isActive()) {
            throw new BusinessRuleException(
                    label + " is " + account.getStatus().name() + " and cannot process transactions.");
        }
    }

    private void enforceDailyOutboundLimit(Account sourceAccount, BigDecimal requestedAmount) {
        LocalDate istToday = clock.instant().atZone(BUSINESS_ZONE).toLocalDate();
        Instant dayStart = istToday.atStartOfDay(BUSINESS_ZONE).toInstant();
        Instant dayEnd = istToday.plusDays(1).atStartOfDay(BUSINESS_ZONE).toInstant();

        BigDecimal usedToday = entryRepository.sumAmountByAccountAndDirectionAndTypesInWindow(
                sourceAccount.getId(),
                EntryDirection.DEBIT,
                DAILY_OUTBOUND_TYPES,
                dayStart,
                dayEnd);
        BigDecimal normalizedUsed = (usedToday != null ? usedToday : Account.ZERO_INR)
                .setScale(Account.MONEY_SCALE, RoundingMode.HALF_EVEN);
        BigDecimal projected = normalizedUsed.add(requestedAmount);

        if (projected.compareTo(sourceAccount.getDailyLimit()) > 0) {
            BigDecimal remaining = sourceAccount.getDailyLimit().subtract(normalizedUsed).max(Account.ZERO_INR);
            throw new BusinessRuleException(
                    "Daily outbound limit exceeded. Remaining daily limit: "
                            + remaining.toPlainString() + " INR.");
        }
    }

    private void debitOrThrowBusinessRule(Account account, BigDecimal amount) {
        try {
            account.debit(amount);
        } catch (IllegalStateException ex) {
            throw new BusinessRuleException(ex.getMessage());
        }
    }

    private BigDecimal normalizePositiveAmount(BigDecimal value) {
        if (value == null) {
            throw new IllegalArgumentException("Amount is required.");
        }
        if (value.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Amount must be greater than 0.0000 INR.");
        }
        if (value.stripTrailingZeros().scale() > Account.MONEY_SCALE) {
            throw new IllegalArgumentException(
                    "Amount supports at most " + Account.MONEY_SCALE + " decimal places.");
        }
        return value.setScale(Account.MONEY_SCALE, RoundingMode.HALF_EVEN);
    }

    private String generateReference(String prefix) {
        return "TXN-" + prefix + "-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
    }
}