package io.github.biswajitsarkarsystems.ledgercore.ledger.service;

import io.github.biswajitsarkarsystems.ledgercore.account.repository.AccountRepository;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.ResourceNotFoundException;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.LedgerEntry;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.LedgerTransaction;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.TransactionType;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.PagedTransactionsResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.TransactionResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.LedgerEntryRepository;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.LedgerTransactionRepository;
import io.github.biswajitsarkarsystems.ledgercore.security.AuthenticatedUser;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransactionSearchService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_KEYWORD_LENGTH = 100;
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("createdAt", "id", "referenceId", "type");

    private final LedgerTransactionRepository ledgerTransactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final AccountRepository accountRepository;

    public TransactionSearchService(
            LedgerTransactionRepository ledgerTransactionRepository,
            LedgerEntryRepository ledgerEntryRepository,
            AccountRepository accountRepository) {
        this.ledgerTransactionRepository = ledgerTransactionRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.accountRepository = accountRepository;
    }

    @Transactional(readOnly = true)
    public PagedTransactionsResponse search(
            AuthenticatedUser principal,
            String query,
            TransactionType type,
            Long accountId,
            Instant from,
            Instant to,
            BigDecimal minAmount,
            BigDecimal maxAmount,
            int page,
            int size,
            String sortBy,
            String sortDir) {
        if (page < 0) {
            throw new IllegalArgumentException("Page index must be 0 or greater.");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("Page size must be between 1 and " + MAX_PAGE_SIZE + ".");
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("Parameter 'from' must be before or equal to 'to'.");
        }
        if (minAmount != null && minAmount.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Parameter 'minAmount' must be non-negative.");
        }
        if (maxAmount != null && maxAmount.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Parameter 'maxAmount' must be non-negative.");
        }
        if (minAmount != null && maxAmount != null && minAmount.compareTo(maxAmount) > 0) {
            throw new IllegalArgumentException("Parameter 'minAmount' must be less than or equal to 'maxAmount'.");
        }

        Sort sort = resolveSort(sortBy, sortDir);
        String keywordPattern = normalizeKeywordPattern(query);

        Long ownerScopeUserId = principal.role() == UserRole.ADMIN ? null : principal.id();
        if (accountId != null) {
            if (principal.role() == UserRole.ADMIN) {
                if (!accountRepository.existsById(accountId)) {
                    throw new ResourceNotFoundException("Account not found.");
                }
            } else {
                accountRepository.findByIdAndOwnerId(accountId, principal.id())
                        .orElseThrow(() -> new ResourceNotFoundException("Account not found."));
            }
        }

        Pageable pageable = PageRequest.of(page, size, sort);
        Page<LedgerTransaction> txPage = ledgerTransactionRepository.searchTransactions(
                ownerScopeUserId,
                accountId,
                type,
                from,
                to,
                minAmount,
                maxAmount,
                keywordPattern,
                pageable);

        List<LedgerTransaction> transactions = txPage.getContent();
        if (transactions.isEmpty()) {
            return new PagedTransactionsResponse(
                    List.of(),
                    txPage.getNumber(),
                    txPage.getSize(),
                    txPage.getTotalElements(),
                    txPage.getTotalPages(),
                    txPage.isLast());
        }

        List<Long> txIds = transactions.stream()
                .map(LedgerTransaction::getId)
                .toList();

        List<LedgerEntry> allEntries = ledgerEntryRepository.findAllByTransactionIdInWithAccount(txIds);
        Map<Long, List<LedgerEntry>> entriesByTxId = new LinkedHashMap<>();
        for (LedgerEntry entry : allEntries) {
            entriesByTxId
                    .computeIfAbsent(entry.getTransaction().getId(), ignored -> new ArrayList<>())
                    .add(entry);
        }

        List<TransactionResponse> content = transactions.stream()
                .map(tx -> TransactionResponse.from(
                        tx,
                        entriesByTxId.getOrDefault(tx.getId(), List.of())))
                .toList();

        return new PagedTransactionsResponse(
                content,
                txPage.getNumber(),
                txPage.getSize(),
                txPage.getTotalElements(),
                txPage.getTotalPages(),
                txPage.isLast());
    }

    private Sort resolveSort(String rawSortBy, String rawSortDir) {
        String field = (rawSortBy == null || rawSortBy.isBlank()) ? "createdAt" : rawSortBy.trim();
        if (!ALLOWED_SORT_FIELDS.contains(field)) {
            throw new IllegalArgumentException(
                    "Invalid sortBy field '" + field + "'. Allowed values: " + ALLOWED_SORT_FIELDS + ".");
        }

        String dirRaw = (rawSortDir == null || rawSortDir.isBlank()) ? "desc" : rawSortDir.trim().toLowerCase(Locale.ROOT);
        Sort.Direction direction;
        if ("asc".equals(dirRaw)) {
            direction = Sort.Direction.ASC;
        } else if ("desc".equals(dirRaw)) {
            direction = Sort.Direction.DESC;
        } else {
            throw new IllegalArgumentException("Invalid sortDir '" + rawSortDir + "'. Allowed values: asc, desc.");
        }

        if ("id".equals(field)) {
            return Sort.by(direction, "id");
        }
        return Sort.by(new Sort.Order(direction, field), new Sort.Order(direction, "id"));
    }

    private String normalizeKeywordPattern(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return null;
        }
        String trimmed = rawQuery.trim();
        if (trimmed.length() > MAX_KEYWORD_LENGTH) {
            throw new IllegalArgumentException("Search query 'q' must be at most " + MAX_KEYWORD_LENGTH + " characters.");
        }
        return "%" + trimmed.toLowerCase(Locale.ROOT) + "%";
    }
}