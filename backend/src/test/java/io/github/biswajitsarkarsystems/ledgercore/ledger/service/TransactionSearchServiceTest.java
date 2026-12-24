package io.github.biswajitsarkarsystems.ledgercore.ledger.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.biswajitsarkarsystems.ledgercore.account.domain.Account;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountType;
import io.github.biswajitsarkarsystems.ledgercore.account.repository.AccountRepository;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.ResourceNotFoundException;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.LedgerEntry;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.LedgerTransaction;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.TransactionType;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.PagedTransactionsResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.LedgerEntryRepository;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.LedgerTransactionRepository;
import io.github.biswajitsarkarsystems.ledgercore.security.AuthenticatedUser;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class TransactionSearchServiceTest {

    @Mock
    private LedgerTransactionRepository ledgerTransactionRepository;

    @Mock
    private LedgerEntryRepository ledgerEntryRepository;

    @Mock
    private AccountRepository accountRepository;

    private TransactionSearchService service;
    private AuthenticatedUser customer;
    private AuthenticatedUser admin;

    @BeforeEach
    void setUp() {
        service = new TransactionSearchService(
                ledgerTransactionRepository,
                ledgerEntryRepository,
                accountRepository);
        customer = new AuthenticatedUser(10L, "alice", "alice@test.local", UserRole.CUSTOMER);
        admin = new AuthenticatedUser(1L, "admin", "admin@test.local", UserRole.ADMIN);
    }

    @Test
    void rejectsDisallowedSortFieldsAndInvalidRanges() {
        assertThatThrownBy(() -> service.search(
                customer, null, null, null, null, null, null, null, 0, 20, "passwordHash", "desc"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid sortBy");

        assertThatThrownBy(() -> service.search(
                customer, null, null, null, null, null, null, null, 0, 20, "createdAt", "sideways"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid sortDir");

        Instant t1 = Instant.parse("2026-12-24T12:00:00Z");
        Instant t2 = Instant.parse("2026-12-23T12:00:00Z");
        assertThatThrownBy(() -> service.search(
                customer, null, null, null, t1, t2, null, null, 0, 20, "createdAt", "desc"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'from'");

        assertThatThrownBy(() -> service.search(
                customer, null, null, null, null, null,
                new BigDecimal("500"), new BigDecimal("100"), 0, 20, "createdAt", "desc"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'minAmount'");
    }

    @Test
    void customerCannotFilterByAnotherUsersAccount() {
        when(accountRepository.findByIdAndOwnerId(99L, 10L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.search(
                customer, null, null, 99L, null, null, null, null, 0, 20, "createdAt", "desc"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void adminSearchAppliesFiltersSortAndBatchLoadsLedgerEntries() {
        User owner = new User("alice", "alice@test.local", "hash", "Alice", UserRole.CUSTOMER, true);
        ReflectionTestUtils.setField(owner, "id", 10L);
        Account accA = new Account("LC-CHK-1", owner, AccountType.CHECKING, new BigDecimal("50000.0000"));
        ReflectionTestUtils.setField(accA, "id", 5L);
        Account accB = new Account("LC-SAV-2", owner, AccountType.SAVINGS, new BigDecimal("50000.0000"));
        ReflectionTestUtils.setField(accB, "id", 6L);

        LedgerTransaction tx = LedgerTransaction.standard("TXN-TRF-100", TransactionType.TRANSFER, owner, "Monthly rent");
        ReflectionTestUtils.setField(tx, "id", 100L);
        ReflectionTestUtils.setField(tx, "createdAt", Instant.parse("2026-12-24T10:00:00Z"));

        LedgerEntry debit = LedgerEntry.debit(tx, accA, new BigDecimal("1250.5000"));
        ReflectionTestUtils.setField(debit, "id", 201L);
        LedgerEntry credit = LedgerEntry.credit(tx, accB, new BigDecimal("1250.5000"));
        ReflectionTestUtils.setField(credit, "id", 202L);

        when(ledgerTransactionRepository.searchTransactions(
                isNull(), isNull(), eq(TransactionType.TRANSFER), isNull(), isNull(),
                eq(new BigDecimal("1000.00")), isNull(), eq("%rent%"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(tx)));
        when(ledgerEntryRepository.findAllByTransactionIdInWithAccount(List.of(100L)))
                .thenReturn(List.of(debit, credit));

        PagedTransactionsResponse result = service.search(
                admin, "  Rent ", TransactionType.TRANSFER, null, null, null,
                new BigDecimal("1000.00"), null, 0, 10, "referenceId", "asc");

        assertThat(result.content()).hasSize(1);
        assertThat(result.content().get(0).referenceId()).isEqualTo("TXN-TRF-100");
        assertThat(result.content().get(0).entries()).hasSize(2);

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(ledgerTransactionRepository).searchTransactions(
                isNull(), isNull(), eq(TransactionType.TRANSFER), isNull(), isNull(),
                eq(new BigDecimal("1000.00")), isNull(), eq("%rent%"), pageableCaptor.capture());

        Sort sort = pageableCaptor.getValue().getSort();
        assertThat(sort.getOrderFor("referenceId").getDirection()).isEqualTo(Sort.Direction.ASC);
        assertThat(sort.getOrderFor("id").getDirection()).isEqualTo(Sort.Direction.ASC);
    }
}