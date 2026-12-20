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
import io.github.biswajitsarkarsystems.ledgercore.common.exception.ConflictException;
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
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import io.github.biswajitsarkarsystems.ledgercore.user.repository.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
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
class LedgerReversalServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-20T15:00:00Z");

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

    private LedgerReversalService reversalService;
    private User adminUser;
    private User customerUser;
    private AuthenticatedUser adminPrincipal;
    private Account accountA;
    private Account accountB;

    @BeforeEach
    void setUp() {
        reversalService = new LedgerReversalService(
                accountRepository,
                userRepository,
                transactionRepository,
                entryRepository,
                idempotencyService);

        adminUser = new User("admin", "admin@ledgercore.local", "x", "Admin", UserRole.ADMIN, true);
        ReflectionTestUtils.setField(adminUser, "id", 2L);

        customerUser = new User("biswajit", "biswajit@example.com", "x", "Biswajit", UserRole.CUSTOMER, true);
        ReflectionTestUtils.setField(customerUser, "id", 10L);

        adminPrincipal = new AuthenticatedUser(2L, "admin", "admin@ledgercore.local", UserRole.ADMIN);

        accountA = new Account("LC-CHK-000000000010", customerUser, AccountType.CHECKING, new BigDecimal("50000"));
        ReflectionTestUtils.setField(accountA, "id", 10L);

        accountB = new Account("LC-SAV-000000000005", customerUser, AccountType.SAVINGS, new BigDecimal("50000"));
        ReflectionTestUtils.setField(accountB, "id", 5L);
    }

    @SuppressWarnings("unchecked")
    private void stubIdempotencyPassthrough() {
        when(idempotencyService.execute(
                any(), anyString(), anyString(), any(), anyInt(), eq(TransactionResponse.class), any()))
                .thenAnswer(inv -> {
                    int status = inv.getArgument(4);
                    Supplier<TransactionResponse> supplier = inv.getArgument(6);
                    return new IdempotentResult<>(status, supplier.get(), false);
                });
    }

    private void stubPersistence() {
        when(transactionRepository.save(any(LedgerTransaction.class))).thenAnswer(inv -> {
            LedgerTransaction tx = inv.getArgument(0);
            ReflectionTestUtils.setField(tx, "id", 200L);
            ReflectionTestUtils.setField(tx, "createdAt", FIXED_NOW);
            return tx;
        });
        when(entryRepository.saveAll(anyList())).thenAnswer(inv -> {
            List<LedgerEntry> entries = inv.getArgument(0);
            long id = 2000L;
            for (LedgerEntry entry : entries) {
                ReflectionTestUtils.setField(entry, "id", id++);
                ReflectionTestUtils.setField(entry, "createdAt", FIXED_NOW);
            }
            return entries;
        });
    }

    @Test
    void reverseTransferSwapsEntriesLocksAccountsInSortedOrderAndRestoresBalances() {
        stubIdempotencyPassthrough();
        stubPersistence();

        accountA.credit(new BigDecimal("500.0000"));
        accountB.credit(new BigDecimal("1500.5000"));

        LedgerTransaction originalTx = LedgerTransaction.standard(
                "TXN-TRF-ORIG1", TransactionType.TRANSFER, customerUser, "Mistaken transfer");
        ReflectionTestUtils.setField(originalTx, "id", 100L);

        List<LedgerEntry> originalEntries = List.of(
                LedgerEntry.debit(originalTx, accountA, new BigDecimal("1500.5000")),
                LedgerEntry.credit(originalTx, accountB, new BigDecimal("1500.5000")));

        when(userRepository.findById(2L)).thenReturn(Optional.of(adminUser));
        when(transactionRepository.findById(100L)).thenReturn(Optional.of(originalTx));
        when(transactionRepository.existsByReversesTransactionId(100L)).thenReturn(false);
        when(entryRepository.findDistinctAccountIdsByTransactionIdOrderByAccountIdAsc(100L))
                .thenReturn(List.of(5L, 10L));
        when(accountRepository.findLockedAllByIdInOrderByIdAsc(List.of(5L, 10L)))
                .thenReturn(List.of(accountB, accountA));
        when(entryRepository.findAllByTransactionIdWithAccount(100L)).thenReturn(originalEntries);

        IdempotentResult<TransactionResponse> result = reversalService.reverseTransaction(
                100L, adminPrincipal, new ReversalRequest("Customer dispute"), "rev-key-1");

        assertThat(result.httpStatus()).isEqualTo(201);
        assertThat(result.body().type()).isEqualTo(TransactionType.REVERSAL);
        assertThat(result.body().reversesTransactionId()).isEqualTo(100L);
        assertThat(result.body().description()).isEqualTo("Customer dispute");
        assertThat(result.body().entries()).hasSize(2);
        assertThat(result.body().entries().get(0).direction()).isEqualTo(EntryDirection.CREDIT);
        assertThat(result.body().entries().get(0).accountId()).isEqualTo(10L);
        assertThat(result.body().entries().get(1).direction()).isEqualTo(EntryDirection.DEBIT);
        assertThat(result.body().entries().get(1).accountId()).isEqualTo(5L);

        assertThat(accountA.getBalance()).isEqualByComparingTo("2000.5000");
        assertThat(accountB.getBalance()).isEqualByComparingTo("0.0000");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Long>> lockOrderCaptor = ArgumentCaptor.forClass(List.class);
        verify(accountRepository).findLockedAllByIdInOrderByIdAsc(lockOrderCaptor.capture());
        assertThat(lockOrderCaptor.getValue()).containsExactly(5L, 10L);
    }

    @Test
    void reverseAllowsFrozenAccountForFraudRecovery() {
        stubIdempotencyPassthrough();
        stubPersistence();

        accountB.credit(new BigDecimal("1000.0000"));
        accountB.freeze();

        LedgerTransaction originalTx = LedgerTransaction.standard(
                "TXN-TRF-FRAUD", TransactionType.TRANSFER, customerUser, "Suspicious transfer");
        ReflectionTestUtils.setField(originalTx, "id", 101L);

        List<LedgerEntry> originalEntries = List.of(
                LedgerEntry.debit(originalTx, accountA, new BigDecimal("1000.0000")),
                LedgerEntry.credit(originalTx, accountB, new BigDecimal("1000.0000")));

        when(userRepository.findById(2L)).thenReturn(Optional.of(adminUser));
        when(transactionRepository.findById(101L)).thenReturn(Optional.of(originalTx));
        when(transactionRepository.existsByReversesTransactionId(101L)).thenReturn(false);
        when(entryRepository.findDistinctAccountIdsByTransactionIdOrderByAccountIdAsc(101L))
                .thenReturn(List.of(5L, 10L));
        when(accountRepository.findLockedAllByIdInOrderByIdAsc(List.of(5L, 10L)))
                .thenReturn(List.of(accountB, accountA));
        when(entryRepository.findAllByTransactionIdWithAccount(101L)).thenReturn(originalEntries);

        IdempotentResult<TransactionResponse> result = reversalService.reverseTransaction(
                101L, adminPrincipal, new ReversalRequest("Fraud clawback"), "rev-key-frozen");

        assertThat(result.body().type()).isEqualTo(TransactionType.REVERSAL);
        assertThat(accountA.getBalance()).isEqualByComparingTo("1000.0000");
        assertThat(accountB.getBalance()).isEqualByComparingTo("0.0000");
    }

    @Test
    void reverseRejectsClosedAccountWithBusinessRuleException() {
        stubIdempotencyPassthrough();

        accountA.close();
        accountB.credit(new BigDecimal("500.0000"));

        LedgerTransaction originalTx = LedgerTransaction.standard(
                "TXN-TRF-CLOSED", TransactionType.TRANSFER, customerUser, "Old transfer");
        ReflectionTestUtils.setField(originalTx, "id", 102L);

        List<LedgerEntry> originalEntries = List.of(
                LedgerEntry.debit(originalTx, accountA, new BigDecimal("500.0000")),
                LedgerEntry.credit(originalTx, accountB, new BigDecimal("500.0000")));

        when(userRepository.findById(2L)).thenReturn(Optional.of(adminUser));
        when(transactionRepository.findById(102L)).thenReturn(Optional.of(originalTx));
        when(transactionRepository.existsByReversesTransactionId(102L)).thenReturn(false);
        when(entryRepository.findDistinctAccountIdsByTransactionIdOrderByAccountIdAsc(102L))
                .thenReturn(List.of(5L, 10L));
        when(accountRepository.findLockedAllByIdInOrderByIdAsc(List.of(5L, 10L)))
                .thenReturn(List.of(accountB, accountA));
        when(entryRepository.findAllByTransactionIdWithAccount(102L)).thenReturn(originalEntries);

        assertThatThrownBy(() -> reversalService.reverseTransaction(
                102L, adminPrincipal, new ReversalRequest("Too late"), "rev-key-closed"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("CLOSED");
    }

    @Test
    void reverseRejectsAlreadyReversedTransactionWithConflict() {
        stubIdempotencyPassthrough();

        LedgerTransaction originalTx = LedgerTransaction.standard(
                "TXN-TRF-DUP", TransactionType.TRANSFER, customerUser, "Original");
        ReflectionTestUtils.setField(originalTx, "id", 103L);

        when(userRepository.findById(2L)).thenReturn(Optional.of(adminUser));
        when(transactionRepository.findById(103L)).thenReturn(Optional.of(originalTx));
        when(transactionRepository.existsByReversesTransactionId(103L)).thenReturn(true);

        assertThatThrownBy(() -> reversalService.reverseTransaction(
                103L, adminPrincipal, new ReversalRequest("Second attempt"), "rev-key-dup"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("already been reversed");
    }

    @Test
    void reverseRejectsReversingAReversalTransaction() {
        stubIdempotencyPassthrough();

        LedgerTransaction baseTx = LedgerTransaction.standard(
                "TXN-TRF-BASE", TransactionType.TRANSFER, customerUser, "Base");
        LedgerTransaction reversalTx = LedgerTransaction.reversal(
                "TXN-REV-1", baseTx, adminUser, "First reversal");
        ReflectionTestUtils.setField(reversalTx, "id", 104L);

        when(userRepository.findById(2L)).thenReturn(Optional.of(adminUser));
        when(transactionRepository.findById(104L)).thenReturn(Optional.of(reversalTx));

        assertThatThrownBy(() -> reversalService.reverseTransaction(
                104L, adminPrincipal, new ReversalRequest("Reverse the reversal"), "rev-key-chain"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("cannot be reversed again");
    }

    @Test
    void reverseRejectsWhenBeneficiaryHasInsufficientBalanceForCompensatingDebit() {
        stubIdempotencyPassthrough();

        accountB.credit(new BigDecimal("200.0000"));

        LedgerTransaction originalTx = LedgerTransaction.standard(
                "TXN-TRF-SPENT", TransactionType.TRANSFER, customerUser, "Transfer");
        ReflectionTestUtils.setField(originalTx, "id", 105L);

        List<LedgerEntry> originalEntries = List.of(
                LedgerEntry.debit(originalTx, accountA, new BigDecimal("500.0000")),
                LedgerEntry.credit(originalTx, accountB, new BigDecimal("500.0000")));

        when(userRepository.findById(2L)).thenReturn(Optional.of(adminUser));
        when(transactionRepository.findById(105L)).thenReturn(Optional.of(originalTx));
        when(transactionRepository.existsByReversesTransactionId(105L)).thenReturn(false);
        when(entryRepository.findDistinctAccountIdsByTransactionIdOrderByAccountIdAsc(105L))
                .thenReturn(List.of(5L, 10L));
        when(accountRepository.findLockedAllByIdInOrderByIdAsc(List.of(5L, 10L)))
                .thenReturn(List.of(accountB, accountA));
        when(entryRepository.findAllByTransactionIdWithAccount(105L)).thenReturn(originalEntries);

        assertThatThrownBy(() -> reversalService.reverseTransaction(
                105L, adminPrincipal, new ReversalRequest("Clawback"), "rev-key-insuff"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Insufficient balance");

        assertThat(accountA.getBalance()).isEqualByComparingTo("0.0000");
        assertThat(accountB.getBalance()).isEqualByComparingTo("200.0000");
    }
}