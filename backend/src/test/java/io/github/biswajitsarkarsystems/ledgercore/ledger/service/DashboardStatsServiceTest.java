package io.github.biswajitsarkarsystems.ledgercore.ledger.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.biswajitsarkarsystems.ledgercore.account.domain.Account;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountType;
import io.github.biswajitsarkarsystems.ledgercore.account.repository.AccountRepository;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.EntryDirection;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.TransactionType;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.DashboardDtos.DashboardStatsResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.LedgerEntryRepository;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.LedgerEntryRepository.AccountAmountSum;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.LedgerEntryRepository.CashflowEntryProjection;
import io.github.biswajitsarkarsystems.ledgercore.security.AuthenticatedUser;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class DashboardStatsServiceTest {

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private LedgerEntryRepository ledgerEntryRepository;

    private DashboardStatsService service;
    private AuthenticatedUser customer;
    private User owner;

    @BeforeEach
    void setUp() {
        // 2026-12-24T20:00:00Z = 2026-12-25T01:30:00+05:30 (Asia/Kolkata next day!)
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-24T20:00:00Z"), ZoneOffset.UTC);
        service = new DashboardStatsService(accountRepository, ledgerEntryRepository, fixedClock);
        customer = new AuthenticatedUser(10L, "alice", "alice@test.local", UserRole.CUSTOMER);
        owner = new User("alice", "alice@test.local", "hash", "Alice", UserRole.CUSTOMER, true);
        ReflectionTestUtils.setField(owner, "id", 10L);
    }

    @Test
    void returnsZeroedStatsAndSeriesWhenUserHasNoAccounts() {
        when(accountRepository.findAllByOwnerIdOrderByCreatedAtDesc(10L)).thenReturn(List.of());

        DashboardStatsResponse stats = service.getStats(customer, null, 7, false);

        assertThat(stats.businessTimezone()).isEqualTo("Asia/Kolkata");
        assertThat(stats.businessDate()).isEqualTo("2026-12-25");
        assertThat(stats.totalAccounts()).isZero();
        assertThat(stats.totalBalance()).isEqualByComparingTo("0.0000");
        assertThat(stats.cashflowSeries()).hasSize(7);
        assertThat(stats.cashflowSeries().get(6).date()).isEqualTo("2026-12-25");
        verifyNoInteractions(ledgerEntryRepository);
    }

    @Test
    void computesIstDailyLimitAndCashflowSeriesAndSerializesMoneyAsStrings() {
        Account activeAcc = new Account("LC-CHK-1", owner, AccountType.CHECKING, new BigDecimal("10000.0000"));
        ReflectionTestUtils.setField(activeAcc, "id", 5L);
        activeAcc.credit(new BigDecimal("4500.5000"));

        Account frozenAcc = new Account("LC-SAV-2", owner, AccountType.SAVINGS, new BigDecimal("20000.0000"));
        ReflectionTestUtils.setField(frozenAcc, "id", 6L);
        frozenAcc.credit(new BigDecimal("1000.0000"));
        frozenAcc.freeze();

        when(accountRepository.findAllByOwnerIdOrderByCreatedAtDesc(10L)).thenReturn(List.of(activeAcc, frozenAcc));

        // IST 2026-12-25 00:00:00 = 2026-12-24T18:30:00Z
        Instant expectedTodayStartUtc = Instant.parse("2026-12-24T18:30:00Z");
        Instant expectedTomorrowStartUtc = Instant.parse("2026-12-25T18:30:00Z");

        AccountAmountSum usedSum = new AccountAmountSum() {
            @Override
            public Long getAccountId() {
                return 5L;
            }

            @Override
            public BigDecimal getTotalAmount() {
                return new BigDecimal("2500.0000");
            }
        };

        when(ledgerEntryRepository.sumAmountByAccountIdsAndDirectionAndTypesInWindow(
                eq(List.of(5L, 6L)),
                eq(EntryDirection.DEBIT),
                eq(List.of(TransactionType.TRANSFER, TransactionType.WITHDRAWAL)),
                eq(expectedTodayStartUtc),
                eq(expectedTomorrowStartUtc)))
                .thenReturn(List.of(usedSum));

        CashflowEntryProjection inflowIst25 = entry(
                EntryDirection.CREDIT, new BigDecimal("5000.0000"), Instant.parse("2026-12-24T19:00:00Z"));
        CashflowEntryProjection outflowIst25 = entry(
                EntryDirection.DEBIT, new BigDecimal("1250.2500"), Instant.parse("2026-12-24T19:30:00Z"));

        when(ledgerEntryRepository.findCashflowEntriesByAccountIdsInWindow(
                eq(List.of(5L, 6L)), any(Instant.class), eq(expectedTomorrowStartUtc)))
                .thenReturn(List.of(inflowIst25, outflowIst25));

        DashboardStatsResponse stats = service.getStats(customer, null, 3, false);

        assertThat(stats.totalAccounts()).isEqualTo(2);
        assertThat(stats.activeAccounts()).isEqualTo(1);
        assertThat(stats.frozenAccounts()).isEqualTo(1);
        assertThat(stats.totalBalance()).isEqualByComparingTo("5500.5000");
        assertThat(stats.totalDailyLimit()).isEqualByComparingTo("10000.0000");
        assertThat(stats.totalDailyLimitUsed()).isEqualByComparingTo("2500.0000");
        assertThat(stats.totalDailyLimitRemaining()).isEqualByComparingTo("7500.0000");
        assertThat(stats.dailyLimitUtilizationPercent()).isEqualTo(25.0);
        assertThat(stats.periodInflow()).isEqualByComparingTo("5000.0000");
        assertThat(stats.periodOutflow()).isEqualByComparingTo("1250.2500");
        assertThat(stats.periodNetCashflow()).isEqualByComparingTo("3749.7500");
        assertThat(stats.cashflowSeries()).hasSize(3);
        assertThat(stats.cashflowSeries().get(2).date()).isEqualTo("2026-12-25");
        assertThat(stats.cashflowSeries().get(2).net()).isEqualByComparingTo("3749.7500");

        ObjectMapper mapper = JsonMapper.builder().build();
        String json = mapper.writeValueAsString(stats);
        assertThat(json).contains("\"totalBalance\":\"5500.5000\"");
        assertThat(json).contains("\"periodNetCashflow\":\"3749.7500\"");

        verify(ledgerEntryRepository).sumAmountByAccountIdsAndDirectionAndTypesInWindow(
                eq(List.of(5L, 6L)),
                eq(EntryDirection.DEBIT),
                eq(List.of(TransactionType.TRANSFER, TransactionType.WITHDRAWAL)),
                eq(expectedTodayStartUtc),
                eq(expectedTomorrowStartUtc));
    }

    @Test
    void validatesDaysBoundsAndAdminAllAccountsAccess() {
        assertThatThrownBy(() -> service.getStats(customer, null, 0, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("days");

        assertThatThrownBy(() -> service.getStats(customer, null, 31, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("days");

        assertThatThrownBy(() -> service.getStats(customer, null, 7, true))
                .isInstanceOf(AccessDeniedException.class);
    }

    private static CashflowEntryProjection entry(EntryDirection direction, BigDecimal amount, Instant createdAt) {
        return new CashflowEntryProjection() {
            @Override
            public EntryDirection getDirection() {
                return direction;
            }

            @Override
            public BigDecimal getAmount() {
                return amount;
            }

            @Override
            public Instant getCreatedAt() {
                return createdAt;
            }
        };
    }
}