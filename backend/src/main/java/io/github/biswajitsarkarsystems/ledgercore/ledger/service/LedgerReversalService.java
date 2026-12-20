package io.github.biswajitsarkarsystems.ledgercore.ledger.service;

import io.github.biswajitsarkarsystems.ledgercore.account.domain.Account;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountStatus;
import io.github.biswajitsarkarsystems.ledgercore.account.repository.AccountRepository;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.BusinessRuleException;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.ConflictException;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.ResourceNotFoundException;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.UnauthorizedException;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.EntryDirection;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.LedgerEntry;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.LedgerTransaction;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.TransactionType;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.ReversalRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.TransactionResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.LedgerEntryRepository;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.LedgerTransactionRepository;
import io.github.biswajitsarkarsystems.ledgercore.ledger.service.IdempotencyService.IdempotentResult;
import io.github.biswajitsarkarsystems.ledgercore.security.AuthenticatedUser;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import io.github.biswajitsarkarsystems.ledgercore.user.repository.UserRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LedgerReversalService {

    private final AccountRepository accountRepository;
    private final UserRepository userRepository;
    private final LedgerTransactionRepository transactionRepository;
    private final LedgerEntryRepository entryRepository;
    private final IdempotencyService idempotencyService;

    public LedgerReversalService(
            AccountRepository accountRepository,
            UserRepository userRepository,
            LedgerTransactionRepository transactionRepository,
            LedgerEntryRepository entryRepository,
            IdempotencyService idempotencyService) {
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.transactionRepository = transactionRepository;
        this.entryRepository = entryRepository;
        this.idempotencyService = idempotencyService;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public IdempotentResult<TransactionResponse> reverseTransaction(
            Long originalTransactionId,
            AuthenticatedUser principal,
            ReversalRequest request,
            String idempotencyKey) {
        if (originalTransactionId == null) {
            throw new IllegalArgumentException("Original transaction ID is required.");
        }
        if (request == null || request.reason() == null || request.reason().isBlank()) {
            throw new IllegalArgumentException("Reversal reason is required.");
        }

        User adminUser = userRepository.findById(principal.id())
                .filter(User::isEnabled)
                .orElseThrow(() -> new UnauthorizedException("Authenticated user account was not found or disabled."));

        return idempotencyService.execute(
                adminUser,
                idempotencyKey,
                "REVERSAL:" + originalTransactionId,
                request,
                HttpStatus.CREATED.value(),
                TransactionResponse.class,
                () -> executeReversal(originalTransactionId, adminUser, request.reason().trim()));
    }

    private TransactionResponse executeReversal(
            Long originalTransactionId,
            User adminUser,
            String reason) {
        LedgerTransaction originalTx = transactionRepository.findById(originalTransactionId)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found."));

        if (originalTx.getType() == TransactionType.REVERSAL) {
            throw new BusinessRuleException("A reversal transaction cannot be reversed again.");
        }

        if (transactionRepository.existsByReversesTransactionId(originalTransactionId)) {
            throw new ConflictException("Transaction has already been reversed.");
        }

        // Fetch only scalar account IDs first so Account entities are NEVER loaded before acquiring FOR UPDATE locks.
        List<Long> sortedAccountIds = entryRepository
                .findDistinctAccountIdsByTransactionIdOrderByAccountIdAsc(originalTransactionId);
        if (sortedAccountIds.isEmpty()) {
            throw new IllegalStateException("Original transaction has no ledger entries to reverse.");
        }

        Map<Long, Account> lockedAccounts = accountRepository.findLockedAllByIdInOrderByIdAsc(sortedAccountIds)
                .stream()
                .collect(Collectors.toMap(
                        Account::getId,
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new));

        if (lockedAccounts.size() != sortedAccountIds.size()) {
            throw new ResourceNotFoundException("One or more participating accounts were not found.");
        }

        // Re-check after acquiring row locks (DB UNIQUE constraint also guards concurrent reversals).
        if (transactionRepository.existsByReversesTransactionId(originalTransactionId)) {
            throw new ConflictException("Transaction has already been reversed.");
        }

        List<LedgerEntry> originalEntries = entryRepository.findAllByTransactionIdWithAccount(originalTransactionId);
        if (originalEntries.isEmpty()) {
            throw new IllegalStateException("Original transaction has no ledger entries to reverse.");
        }

        validateAccountsForReversal(originalEntries, lockedAccounts);

        LedgerTransaction reversalTx = transactionRepository.save(LedgerTransaction.reversal(
                generateReference(),
                originalTx,
                adminUser,
                reason));

        List<LedgerEntry> compensatingEntries = new ArrayList<>(originalEntries.size());
        for (LedgerEntry originalEntry : originalEntries) {
            Account account = lockedAccounts.get(originalEntry.getAccount().getId());
            BigDecimal amount = originalEntry.getAmount();

            if (originalEntry.getDirection() == EntryDirection.DEBIT) {
                account.credit(amount);
                compensatingEntries.add(LedgerEntry.credit(reversalTx, account, amount));
            } else {
                debitOrThrowBusinessRule(account, amount);
                compensatingEntries.add(LedgerEntry.debit(reversalTx, account, amount));
            }
        }

        List<LedgerEntry> savedEntries = entryRepository.saveAll(compensatingEntries);
        accountRepository.saveAll(new ArrayList<>(lockedAccounts.values()));

        return TransactionResponse.from(reversalTx, savedEntries);
    }

    private void validateAccountsForReversal(
            List<LedgerEntry> originalEntries,
            Map<Long, Account> lockedAccounts) {
        Map<Long, BigDecimal> netBalanceDelta = new LinkedHashMap<>();

        for (LedgerEntry entry : originalEntries) {
            Long accountId = entry.getAccount().getId();
            Account account = lockedAccounts.get(accountId);

            if (account.getStatus() == AccountStatus.CLOSED) {
                throw new BusinessRuleException(
                        "Cannot reverse transaction: account " + account.getAccountNumber() + " is CLOSED.");
            }

            BigDecimal delta = entry.getDirection() == EntryDirection.DEBIT
                    ? entry.getAmount()
                    : entry.getAmount().negate();
            netBalanceDelta.merge(accountId, delta, BigDecimal::add);
        }

        for (Map.Entry<Long, BigDecimal> deltaEntry : netBalanceDelta.entrySet()) {
            Account account = lockedAccounts.get(deltaEntry.getKey());
            if (!account.isSystemCash()) {
                BigDecimal projectedBalance = account.getBalance().add(deltaEntry.getValue());
                if (projectedBalance.compareTo(BigDecimal.ZERO) < 0) {
                    throw new BusinessRuleException(
                            "Insufficient balance in account "
                                    + account.getAccountNumber()
                                    + " to complete reversal.");
                }
            }
        }
    }

    private void debitOrThrowBusinessRule(Account account, BigDecimal amount) {
        try {
            account.debit(amount);
        } catch (IllegalStateException ex) {
            throw new BusinessRuleException(ex.getMessage());
        }
    }

    private String generateReference() {
        return "TXN-REV-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
    }
}