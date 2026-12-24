package io.github.biswajitsarkarsystems.ledgercore.ledger.service;

import io.github.biswajitsarkarsystems.ledgercore.account.domain.Account;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountStatus;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountType;
import io.github.biswajitsarkarsystems.ledgercore.account.repository.AccountRepository;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.ResourceNotFoundException;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.EntryDirection;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.TransactionType;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.DashboardDtos.AccountDailyLimitSummary;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.DashboardDtos.CashflowPoint;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.DashboardDtos.DashboardStatsResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.LedgerEntryRepository;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.LedgerEntryRepository.AccountAmountSum;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.LedgerEntryRepository.CashflowEntryProjection;
import io.github.biswajitsarkarsystems.ledgercore.security.AuthenticatedUser;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DashboardStatsService {

    public static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Kolkata");
    private static final int MIN_DAYS = 1;
    private static final int MAX_DAYS = 30;
    private static final List<TransactionType> DAILY_OUTBOUND_TYPES =
            List.of(TransactionType.TRANSFER, TransactionType.WITHDRAWAL);

    private final AccountRepository accountRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final Clock clock;

    @Autowired
    public DashboardStatsService(
            AccountRepository accountRepository,
            LedgerEntryRepository ledgerEntryRepository) {
        this(accountRepository, ledgerEntryRepository, Clock.systemUTC());
    }

    DashboardStatsService(
            AccountRepository accountRepository,
            LedgerEntryRepository ledgerEntryRepository,
            Clock clock) {
        this.accountRepository = accountRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public DashboardStatsResponse getStats(
            AuthenticatedUser principal,
            Long accountId,
            int days,
            boolean allAccounts) {
        if (days < MIN_DAYS || days > MAX_DAYS) {
            throw new IllegalArgumentException(
                    "Parameter 'days' must be between " + MIN_DAYS + " and " + MAX_DAYS + ".");
        }
        if (allAccounts && principal.role() != UserRole.ADMIN) {
            throw new AccessDeniedException("Only administrators can query platform-wide dashboard statistics.");
        }

        List<Account> scopedAccounts = resolveScopedAccounts(principal, accountId, allAccounts);

        Instant now = Instant.now(clock);
        LocalDate businessToday = now.atZone(BUSINESS_ZONE).toLocalDate();
        Instant todayStartUtc = businessToday.atStartOfDay(BUSINESS_ZONE).toInstant();
        Instant tomorrowStartUtc = businessToday.plusDays(1).atStartOfDay(BUSINESS_ZONE).toInstant();

        LocalDate seriesStartDate = businessToday.minusDays(days - 1L);
        Instant seriesStartUtc = seriesStartDate.atStartOfDay(BUSINESS_ZONE).toInstant();

        Map<LocalDate, BigDecimal[]> dailyBuckets = new LinkedHashMap<>();
        for (int i = 0; i < days; i++) {
            LocalDate day = seriesStartDate.plusDays(i);
            dailyBuckets.put(day, new BigDecimal[] {Account.ZERO_INR, Account.ZERO_INR});
        }

        if (scopedAccounts.isEmpty()) {
            return new DashboardStatsResponse(
                    Account.CURRENCY_INR,
                    BUSINESS_ZONE.getId(),
                    businessToday.toString(),
                    now,
                    0,
                    0,
                    0,
                    0,
                    Account.ZERO_INR,
                    Account.ZERO_INR,
                    Account.ZERO_INR,
                    Account.ZERO_INR,
                    0.0,
                    Account.ZERO_INR,
                    Account.ZERO_INR,
                    Account.ZERO_INR,
                    List.of(),
                    toCashflowPoints(dailyBuckets));
        }

        List<Long> accountIds = scopedAccounts.stream().map(Account::getId).toList();

        Map<Long, BigDecimal> usedTodayByAccount = new HashMap<>();
        for (AccountAmountSum row : ledgerEntryRepository.sumAmountByAccountIdsAndDirectionAndTypesInWindow(
                accountIds, EntryDirection.DEBIT, DAILY_OUTBOUND_TYPES, todayStartUtc, tomorrowStartUtc)) {
            usedTodayByAccount.put(row.getAccountId(), scale(row.getTotalAmount()));
        }

        BigDecimal totalBalance = Account.ZERO_INR;
        BigDecimal totalDailyLimit = Account.ZERO_INR;
        BigDecimal totalDailyLimitUsed = Account.ZERO_INR;
        int activeCount = 0;
        int frozenCount = 0;
        int closedCount = 0;

        List<AccountDailyLimitSummary> accountSummaries = new ArrayList<>(scopedAccounts.size());
        for (Account account : scopedAccounts) {
            BigDecimal balance = scale(account.getBalance());
            BigDecimal limit = scale(account.getDailyLimit());
            BigDecimal used = usedTodayByAccount.getOrDefault(account.getId(), Account.ZERO_INR);
            BigDecimal remaining = scale(limit.subtract(used).max(Account.ZERO_INR));

            totalBalance = scale(totalBalance.add(balance));
            if (account.getStatus() == AccountStatus.ACTIVE) {
                activeCount++;
                totalDailyLimit = scale(totalDailyLimit.add(limit));
                totalDailyLimitUsed = scale(totalDailyLimitUsed.add(used));
            } else if (account.getStatus() == AccountStatus.FROZEN) {
                frozenCount++;
            } else if (account.getStatus() == AccountStatus.CLOSED) {
                closedCount++;
            }

            accountSummaries.add(new AccountDailyLimitSummary(
                    account.getId(),
                    account.getAccountNumber(),
                    account.getType(),
                    account.getStatus(),
                    balance,
                    limit,
                    used,
                    remaining,
                    calculatePercent(used, limit)));
        }

        BigDecimal totalDailyLimitRemaining = scale(totalDailyLimit.subtract(totalDailyLimitUsed).max(Account.ZERO_INR));

        BigDecimal periodInflow = Account.ZERO_INR;
        BigDecimal periodOutflow = Account.ZERO_INR;
        for (CashflowEntryProjection entry : ledgerEntryRepository.findCashflowEntriesByAccountIdsInWindow(
                accountIds, seriesStartUtc, tomorrowStartUtc)) {
            LocalDate entryDateIst = entry.getCreatedAt().atZone(BUSINESS_ZONE).toLocalDate();
            BigDecimal[] bucket = dailyBuckets.get(entryDateIst);
            if (bucket == null) {
                continue;
            }
            BigDecimal amount = scale(entry.getAmount());
            if (entry.getDirection() == EntryDirection.CREDIT) {
                bucket[0] = scale(bucket[0].add(amount));
                periodInflow = scale(periodInflow.add(amount));
            } else {
                bucket[1] = scale(bucket[1].add(amount));
                periodOutflow = scale(periodOutflow.add(amount));
            }
        }

        BigDecimal periodNet = scale(periodInflow.subtract(periodOutflow));

        return new DashboardStatsResponse(
                Account.CURRENCY_INR,
                BUSINESS_ZONE.getId(),
                businessToday.toString(),
                now,
                scopedAccounts.size(),
                activeCount,
                frozenCount,
                closedCount,
                totalBalance,
                totalDailyLimit,
                totalDailyLimitUsed,
                totalDailyLimitRemaining,
                calculatePercent(totalDailyLimitUsed, totalDailyLimit),
                periodInflow,
                periodOutflow,
                periodNet,
                accountSummaries,
                toCashflowPoints(dailyBuckets));
    }

    private List<Account> resolveScopedAccounts(
            AuthenticatedUser principal,
            Long accountId,
            boolean allAccounts) {
        if (accountId != null) {
            Account account = principal.role() == UserRole.ADMIN
                    ? accountRepository.findById(accountId)
                    .filter(a -> !a.isSystemCash())
                    .orElseThrow(() -> new ResourceNotFoundException("Account not found."))
                    : accountRepository.findByIdAndOwnerId(accountId, principal.id())
                    .orElseThrow(() -> new ResourceNotFoundException("Account not found."));
            return List.of(account);
        }

        if (allAccounts) {
            return accountRepository.findAllByTypeNotOrderByCreatedAtDesc(AccountType.SYSTEM_CASH);
        }

        return accountRepository.findAllByOwnerIdOrderByCreatedAtDesc(principal.id())
                .stream()
                .filter(a -> !a.isSystemCash())
                .toList();
    }

    private List<CashflowPoint> toCashflowPoints(Map<LocalDate, BigDecimal[]> dailyBuckets) {
        List<CashflowPoint> points = new ArrayList<>(dailyBuckets.size());
        for (Map.Entry<LocalDate, BigDecimal[]> entry : dailyBuckets.entrySet()) {
            BigDecimal inflow = scale(entry.getValue()[0]);
            BigDecimal outflow = scale(entry.getValue()[1]);
            BigDecimal net = scale(inflow.subtract(outflow));
            points.add(new CashflowPoint(entry.getKey().toString(), inflow, outflow, net));
        }
        return points;
    }

    private BigDecimal scale(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(Account.MONEY_SCALE, RoundingMode.HALF_EVEN);
    }

    private double calculatePercent(BigDecimal used, BigDecimal limit) {
        if (limit == null || limit.compareTo(BigDecimal.ZERO) <= 0) {
            return 0.0;
        }
        return used.multiply(BigDecimal.valueOf(100))
                .divide(limit, 2, RoundingMode.HALF_UP)
                .min(BigDecimal.valueOf(100.0))
                .doubleValue();
    }
}