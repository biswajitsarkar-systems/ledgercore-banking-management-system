package io.github.biswajitsarkarsystems.ledgercore.ledger.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import io.github.biswajitsarkarsystems.ledgercore.account.domain.Account;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountType;
import io.github.biswajitsarkarsystems.ledgercore.account.repository.AccountRepository;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.EntryDirection;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.ReconciliationReportResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.LedgerEntryRepository;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.LedgerEntryRepository.AccountLedgerSum;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.LedgerTransactionRepository;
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
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class LedgerReconciliationServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-20T16:00:00Z");
    private static final Sort BY_ID_ASC = Sort.by(Sort.Direction.ASC, "id");

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private LedgerTransactionRepository transactionRepository;

    @Mock
    private LedgerEntryRepository entryRepository;

    private LedgerReconciliationService reconciliationService;
    private Account systemCash;
    private Account accountA;
    private Account accountB;

    @BeforeEach
    void setUp() {
        reconciliationService = new LedgerReconciliationService(
                accountRepository,
                transactionRepository,
                entryRepository,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC));

        User sys = new User("system", "system@ledgercore.internal", "x", "System", UserRole.ADMIN, false);
        User customer = new User("biswajit", "biswajit@example.com", "x", "Biswajit", UserRole.CUSTOMER, true);

        systemCash = new Account("SYS-INR-CASH-0001", sys, AccountType.SYSTEM_CASH, BigDecimal.ZERO);
        ReflectionTestUtils.setField(systemCash, "id", 1L);

        accountA = new Account("LC-CHK-000000000010", customer, AccountType.CHECKING, new BigDecimal("50000"));
        ReflectionTestUtils.setField(accountA, "id", 10L);

        accountB = new Account("LC-SAV-000000000011", customer, AccountType.SAVINGS, new BigDecimal("50000"));
        ReflectionTestUtils.setField(accountB, "id", 11L);
    }

    @Test
    void returnsBalancedReportWhenGlobalSumsAreZeroAndAllAccountsMatchLedger() {
        systemCash.debit(new BigDecimal("1000.0000"));
        accountA.credit(new BigDecimal("600.0000"));
        accountB.credit(new BigDecimal("400.0000"));

        when(accountRepository.findAll(BY_ID_ASC)).thenReturn(List.of(systemCash, accountA, accountB));
        when(entryRepository.calculateGlobalSignedBalance(EntryDirection.CREDIT))
                .thenReturn(BigDecimal.ZERO);
        when(entryRepository.calculateAllAccountSignedBalances(EntryDirection.CREDIT))
                .thenReturn(List.of(
                        sumRow(1L, new BigDecimal("-1000.0000")),
                        sumRow(10L, new BigDecimal("600.0000")),
                        sumRow(11L, new BigDecimal("400.0000"))));
        when(transactionRepository.count()).thenReturn(2L);
        when(entryRepository.count()).thenReturn(4L);

        ReconciliationReportResponse report = reconciliationService.reconcile();

        assertThat(report.balanced()).isTrue();
        assertThat(report.checkedAt()).isEqualTo(FIXED_NOW);
        assertThat(report.currency()).isEqualTo("INR");
        assertThat(report.totalAccountsChecked()).isEqualTo(3);
        assertThat(report.totalTransactions()).isEqualTo(2);
        assertThat(report.totalLedgerEntries()).isEqualTo(4);
        assertThat(report.globalLedgerZeroSum()).isTrue();
        assertThat(report.globalAccountsZeroSum()).isTrue();
        assertThat(report.globalLedgerSignedSum()).isEqualByComparingTo("0.0000");
        assertThat(report.globalAccountsBalanceSum()).isEqualByComparingTo("0.0000");
        assertThat(report.discrepancies()).isEmpty();
    }

    @Test
    void detectsAccountBalanceDriftAndMarksReportUnbalanced() {
        systemCash.debit(new BigDecimal("1000.0000"));
        // Simulate corrupted cached balance on accountA (should be 1000.0000, drifted to 1050.0000)
        accountA.credit(new BigDecimal("1050.0000"));

        when(accountRepository.findAll(BY_ID_ASC)).thenReturn(List.of(systemCash, accountA));
        when(entryRepository.calculateGlobalSignedBalance(EntryDirection.CREDIT))
                .thenReturn(BigDecimal.ZERO);
        when(entryRepository.calculateAllAccountSignedBalances(EntryDirection.CREDIT))
                .thenReturn(List.of(
                        sumRow(1L, new BigDecimal("-1000.0000")),
                        sumRow(10L, new BigDecimal("1000.0000"))));
        when(transactionRepository.count()).thenReturn(1L);
        when(entryRepository.count()).thenReturn(2L);

        ReconciliationReportResponse report = reconciliationService.reconcile();

        assertThat(report.balanced()).isFalse();
        assertThat(report.globalLedgerZeroSum()).isTrue();
        assertThat(report.globalAccountsZeroSum()).isFalse();
        assertThat(report.globalAccountsBalanceSum()).isEqualByComparingTo("50.0000");
        assertThat(report.discrepancies()).hasSize(1);
        assertThat(report.discrepancies().get(0).accountId()).isEqualTo(10L);
        assertThat(report.discrepancies().get(0).storedBalance()).isEqualByComparingTo("1050.0000");
        assertThat(report.discrepancies().get(0).ledgerComputedBalance()).isEqualByComparingTo("1000.0000");
        assertThat(report.discrepancies().get(0).discrepancy()).isEqualByComparingTo("50.0000");
    }

    @Test
    void handlesEmptyLedgerWhenAllAccountsHaveZeroBalance() {
        when(accountRepository.findAll(BY_ID_ASC)).thenReturn(List.of(systemCash, accountA));
        when(entryRepository.calculateGlobalSignedBalance(EntryDirection.CREDIT)).thenReturn(null);
        when(entryRepository.calculateAllAccountSignedBalances(EntryDirection.CREDIT)).thenReturn(List.of());
        when(transactionRepository.count()).thenReturn(0L);
        when(entryRepository.count()).thenReturn(0L);

        ReconciliationReportResponse report = reconciliationService.reconcile();

        assertThat(report.balanced()).isTrue();
        assertThat(report.globalLedgerSignedSum()).isEqualByComparingTo("0.0000");
        assertThat(report.globalAccountsBalanceSum()).isEqualByComparingTo("0.0000");
        assertThat(report.discrepancies()).isEmpty();
    }

    private AccountLedgerSum sumRow(Long accountId, BigDecimal netBalance) {
        return new AccountLedgerSum() {
            @Override
            public Long getAccountId() {
                return accountId;
            }

            @Override
            public BigDecimal getNetBalance() {
                return netBalance;
            }
        };
    }
}