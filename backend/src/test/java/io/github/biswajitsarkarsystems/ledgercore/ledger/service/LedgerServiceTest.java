package io.github.biswajitsarkarsystems.ledgercore.ledger.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.biswajitsarkarsystems.ledgercore.account.domain.Account;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountType;
import io.github.biswajitsarkarsystems.ledgercore.account.repository.AccountRepository;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.BusinessRuleException;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.ResourceNotFoundException;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.EntryDirection;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.LedgerEntry;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.LedgerTransaction;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.TransactionType;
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
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class LedgerServiceTest {

    // 2026-12-20T14:30:00Z = 2026-12-20T20:00:00+05:30 (IST day: 2026-12-20)
    private static final Instant FIXED_NOW = Instant.parse("2026-12-20T14:30:00Z");
    private static final Instant EXPECTED_IST_DAY_START = Instant.parse("2026-12-19T18:30:00Z");
    private static final Instant EXPECTED_IST_DAY_END = Instant.parse("2026-12-20T18:30:00Z");

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private LedgerTransactionRepository transactionRepository;

    @Mock
    private LedgerEntryRepository entryRepository;

    @Mock
    private IdempotencyService idempotencyService;

    private LedgerService ledgerService;
    private User systemUser;
    private User adminUser;
    private User customerUser;
    private User otherUser;
    private AuthenticatedUser adminPrincipal;
    private AuthenticatedUser customerPrincipal;
    private Account systemCash;
    private Account accountA;
    private Account accountB;

    @BeforeEach
    void setUp() {
        ledgerService = new LedgerService(
                accountRepository,
                userRepository,
                transactionRepository,
                entryRepository,
                idempotencyService,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC));

        systemUser = new User("system", "system@ledgercore.internal", "x", "System", UserRole.ADMIN, false);
        ReflectionTestUtils.setField(systemUser, "id", 1L);

        adminUser = new User("admin", "admin@ledgercore.local", "x", "Admin", UserRole.ADMIN, true);
        ReflectionTestUtils.setField(adminUser, "id", 2L);

        customerUser = new User("biswajit", "biswajit@example.com", "x", "Biswajit", UserRole.CUSTOMER, true);
        ReflectionTestUtils.setField(customerUser, "id", 10L);

        otherUser = new User("other", "other@example.com", "x", "Other", UserRole.CUSTOMER, true);
        ReflectionTestUtils.setField(otherUser, "id", 20L);

        adminPrincipal = new AuthenticatedUser(2L, "admin", "admin@ledgercore.local", UserRole.ADMIN);
        customerPrincipal = new AuthenticatedUser(10L, "biswajit", "biswajit@example.com", UserRole.CUSTOMER);

        systemCash = new Account("SYS-INR-CASH-0001", systemUser, AccountType.SYSTEM_CASH, BigDecimal.ZERO);
        ReflectionTestUtils.setField(systemCash, "id", 1L);

        accountA = new Account("LC-CHK-000000000010", customerUser, AccountType.CHECKING, new BigDecimal("5000.0000"));
        ReflectionTestUtils.setField(accountA, "id", 10L);

        accountB = new Account("LC-SAV-000000000005", otherUser, AccountType.SAVINGS, new BigDecimal("5000.0000"));
        ReflectionTestUtils.setField(accountB, "id", 5L);
    }

    @SuppressWarnings("unchecked")
    private void stubIdempotencyPassthrough() {
        when(idempotencyService.execute(any(), anyString(), anyString(), any(), anyInt(), eq(TransactionResponse.class), any()))
                .thenAnswer(inv -> {
                    int status = inv.getArgument(4);
                    Supplier<TransactionResponse> supplier = inv.getArgument(6);
                    return new IdempotentResult<>(status, supplier.get(), false);
                });
    }

    private void stubPersistence() {
        when(transactionRepository.save(any(LedgerTransaction.class))).thenAnswer(inv -> {
            LedgerTransaction tx = inv.getArgument(0);
            ReflectionTestUtils.setField(tx, "id", 100L);
            ReflectionTestUtils.setField(tx, "createdAt", FIXED_NOW);
            return tx;
        });
        when(entryRepository.saveAll(anyList())).thenAnswer(inv -> {
            List<LedgerEntry> entries = inv.getArgument(0);
            long id = 1000L;
            for (LedgerEntry entry : entries) {
                ReflectionTestUtils.setField(entry, "id", id++);
                ReflectionTestUtils.setField(entry, "createdAt", FIXED_NOW);
            }
            return entries;
        });
    }

    @Test
    void adminDepositDebitsSystemCashAndCreditsCustomerWithBalancedEntries() {
        stubIdempotencyPassthrough();
        stubPersistence();

        when(userRepository.findById(2L)).thenReturn(Optional.of(adminUser));
        when(accountRepository.findIdByType(AccountType.SYSTEM_CASH)).thenReturn(Optional.of(1L));
        when(accountRepository.findLockedAllByIdInOrderByIdAsc(List.of(1L, 10L)))
                .thenReturn(List.of(systemCash, accountA));

        IdempotentResult<TransactionResponse> result = ledgerService.deposit(
                adminPrincipal,
                new DepositRequest(10L, new BigDecimal("2500.50"), "Cash deposit"),
                "dep-key-1");

        assertThat(result.httpStatus()).isEqualTo(201);
        assertThat(result.body().type()).isEqualTo(TransactionType.DEPOSIT);
        assertThat(result.body().entries()).hasSize(2);
        assertThat(systemCash.getBalance()).isEqualByComparingTo("-2500.5000");
        assertThat(accountA.getBalance()).isEqualByComparingTo("2500.5000");
        assertThat(systemCash.getBalance().add(accountA.getBalance())).isEqualByComparingTo("0.0000");
    }

    @Test
    void transferLocksAccountsInAscendingIdOrderAndMovesFundsAtomically() {
        stubIdempotencyPassthrough();
        stubPersistence();
        accountA.credit(new BigDecimal("3000.0000"));

        when(userRepository.findById(10L)).thenReturn(Optional.of(customerUser));
        when(accountRepository.findLockedAllByIdInOrderByIdAsc(List.of(5L, 10L)))
                .thenReturn(List.of(accountB, accountA));
        when(entryRepository.sumAmountByAccountAndDirectionAndTypesInWindow(
                eq(10L),
                eq(EntryDirection.DEBIT),
                eq(List.of(TransactionType.WITHDRAWAL, TransactionType.TRANSFER)),
                eq(EXPECTED_IST_DAY_START),
                eq(EXPECTED_IST_DAY_END)))
                .thenReturn(new BigDecimal("1000.0000"));

        IdempotentResult<TransactionResponse> result = ledgerService.transfer(
                customerPrincipal,
                new TransferRequest(10L, 5L, new BigDecimal("1250.25"), "Peer transfer"),
                "trf-key-1");

        assertThat(result.body().type()).isEqualTo(TransactionType.TRANSFER);
        assertThat(accountA.getBalance()).isEqualByComparingTo("1749.7500");
        assertThat(accountB.getBalance()).isEqualByComparingTo("1250.2500");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Long>> lockOrderCaptor = ArgumentCaptor.forClass(List.class);
        verify(accountRepository).findLockedAllByIdInOrderByIdAsc(lockOrderCaptor.capture());
        assertThat(lockOrderCaptor.getValue()).containsExactly(5L, 10L);
    }

    @Test
    void dailyLimitUsesAsiaKolkataMidnightBoundaryWhenUtcIsPreviousDay() {
        // 2026-12-20T19:00:00Z = 2026-12-21T00:30:00+05:30 (IST day is already Dec 21!)
        LedgerService istBoundaryService = new LedgerService(
                accountRepository,
                userRepository,
                transactionRepository,
                entryRepository,
                idempotencyService,
                Clock.fixed(Instant.parse("2026-12-20T19:00:00Z"), ZoneOffset.UTC));

        stubIdempotencyPassthrough();
        stubPersistence();
        accountA.credit(new BigDecimal("2000.0000"));

        when(userRepository.findById(10L)).thenReturn(Optional.of(customerUser));
        when(accountRepository.findLockedAllByIdInOrderByIdAsc(List.of(5L, 10L)))
                .thenReturn(List.of(accountB, accountA));
        when(entryRepository.sumAmountByAccountAndDirectionAndTypesInWindow(
                eq(10L),
                eq(EntryDirection.DEBIT),
                eq(List.of(TransactionType.WITHDRAWAL, TransactionType.TRANSFER)),
                eq(Instant.parse("2026-12-20T18:30:00Z")),
                eq(Instant.parse("2026-12-21T18:30:00Z"))))
                .thenReturn(BigDecimal.ZERO);

        IdempotentResult<TransactionResponse> result = istBoundaryService.transfer(
                customerPrincipal,
                new TransferRequest(10L, 5L, new BigDecimal("500.00"), "Post-midnight IST"),
                "trf-ist-boundary");

        assertThat(result.httpStatus()).isEqualTo(201);
        verify(entryRepository).sumAmountByAccountAndDirectionAndTypesInWindow(
                eq(10L),
                eq(EntryDirection.DEBIT),
                eq(List.of(TransactionType.WITHDRAWAL, TransactionType.TRANSFER)),
                eq(Instant.parse("2026-12-20T18:30:00Z")),
                eq(Instant.parse("2026-12-21T18:30:00Z")));
    }

    @Test
    void withdrawalRejectsWhenDailyOutboundLimitWouldBeExceeded() {
        stubIdempotencyPassthrough();
        accountA.credit(new BigDecimal("4000.0000"));

        when(userRepository.findById(10L)).thenReturn(Optional.of(customerUser));
        when(accountRepository.findIdByType(AccountType.SYSTEM_CASH)).thenReturn(Optional.of(1L));
        when(accountRepository.findLockedAllByIdInOrderByIdAsc(List.of(1L, 10L)))
                .thenReturn(List.of(systemCash, accountA));
        when(entryRepository.sumAmountByAccountAndDirectionAndTypesInWindow(
                eq(10L),
                eq(EntryDirection.DEBIT),
                eq(List.of(TransactionType.WITHDRAWAL, TransactionType.TRANSFER)),
                eq(EXPECTED_IST_DAY_START),
                eq(EXPECTED_IST_DAY_END)))
                .thenReturn(new BigDecimal("4500.0000"));

        assertThatThrownBy(() -> ledgerService.withdraw(
                customerPrincipal,
                new WithdrawalRequest(10L, new BigDecimal("600.00"), "ATM"),
                "wdr-key-limit"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Daily outbound limit exceeded")
                .hasMessageContaining("500.0000 INR");
    }

    @Test
    void transferRejectsWhenSourceAccountIsFrozenOrDestinationIsClosed() {
        stubIdempotencyPassthrough();
        accountA.credit(new BigDecimal("1000.0000"));
        accountA.freeze();

        when(userRepository.findById(10L)).thenReturn(Optional.of(customerUser));
        when(accountRepository.findLockedAllByIdInOrderByIdAsc(List.of(5L, 10L)))
                .thenReturn(List.of(accountB, accountA));

        assertThatThrownBy(() -> ledgerService.transfer(
                customerPrincipal,
                new TransferRequest(10L, 5L, new BigDecimal("100.00"), "Blocked"),
                "trf-key-frozen"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("FROZEN");
    }

    @Test
    void customerCannotTransferFromAnotherUsersAccount() {
        stubIdempotencyPassthrough();

        when(userRepository.findById(10L)).thenReturn(Optional.of(customerUser));
        when(accountRepository.findLockedAllByIdInOrderByIdAsc(List.of(5L, 10L)))
                .thenReturn(List.of(accountB, accountA));

        assertThatThrownBy(() -> ledgerService.transfer(
                customerPrincipal,
                new TransferRequest(5L, 10L, new BigDecimal("50.00"), "Unauthorized debit"),
                "trf-key-unauth"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void adminCannotTransferFromAnotherUsersAccount() {
        stubIdempotencyPassthrough();

        when(userRepository.findById(2L)).thenReturn(Optional.of(adminUser));
        when(accountRepository.findLockedAllByIdInOrderByIdAsc(List.of(5L, 10L)))
                .thenReturn(List.of(accountB, accountA));

        assertThatThrownBy(() -> ledgerService.transfer(
                adminPrincipal,
                new TransferRequest(10L, 5L, new BigDecimal("50.00"), "Admin transfer blocked"),
                "trf-key-admin-unauth"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void adminCannotWithdrawFromAnotherUsersAccount() {
        stubIdempotencyPassthrough();

        when(userRepository.findById(2L)).thenReturn(Optional.of(adminUser));
        when(accountRepository.findIdByType(AccountType.SYSTEM_CASH)).thenReturn(Optional.of(1L));
        when(accountRepository.findLockedAllByIdInOrderByIdAsc(List.of(1L, 10L)))
                .thenReturn(List.of(systemCash, accountA));

        assertThatThrownBy(() -> ledgerService.withdraw(
                adminPrincipal,
                new WithdrawalRequest(10L, new BigDecimal("50.00"), "Admin withdrawal blocked"),
                "wdr-key-admin-unauth"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void transferRejectsSameSourceAndDestinationAccount() {
        assertThatThrownBy(() -> ledgerService.transfer(
                customerPrincipal,
                new TransferRequest(10L, 10L, new BigDecimal("100.00"), "Self transfer"),
                "trf-key-self"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must be different");
    }
}