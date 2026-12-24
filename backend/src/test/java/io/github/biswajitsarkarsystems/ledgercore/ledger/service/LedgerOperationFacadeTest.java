package io.github.biswajitsarkarsystems.ledgercore.ledger.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.biswajitsarkarsystems.ledgercore.common.exception.ConflictException;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.TransactionType;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.DepositRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.TransactionResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.TransferRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.service.IdempotencyService.IdempotentResult;
import io.github.biswajitsarkarsystems.ledgercore.security.AuthenticatedUser;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;

@ExtendWith(MockitoExtension.class)
class LedgerOperationFacadeTest {

    @Mock
    private LedgerService ledgerService;

    @Mock
    private LedgerReversalService ledgerReversalService;

    @Mock
    private IdempotencyService idempotencyService;

    private LedgerOperationFacade facade;
    private AuthenticatedUser customer;
    private AuthenticatedUser admin;

    @BeforeEach
    void setUp() {
        facade = new LedgerOperationFacade(
                ledgerService,
                ledgerReversalService,
                idempotencyService,
                ignoredMs -> {
                });
        customer = new AuthenticatedUser(10L, "alice", "alice@test.local", UserRole.CUSTOMER);
        admin = new AuthenticatedUser(2L, "admin", "admin@ledgercore.local", UserRole.ADMIN);
    }

    @Test
    void retriesTransferOnPessimisticLockingFailureAndSucceeds() {
        TransferRequest req = new TransferRequest(5L, 6L, new BigDecimal("250.00"), "Retry test");
        TransactionResponse tx = new TransactionResponse(
                10L, "TXN-TRF-1", TransactionType.TRANSFER, null, 10L, "Retry test", Instant.now(), List.of());
        IdempotentResult<TransactionResponse> expected = new IdempotentResult<>(201, tx, false);

        when(ledgerService.transfer(customer, req, "trf-key-1"))
                .thenThrow(new CannotAcquireLockException("Deadlock found"))
                .thenReturn(expected);

        IdempotentResult<TransactionResponse> result = facade.transfer(customer, req, "trf-key-1");

        assertThat(result).isEqualTo(expected);
        verify(ledgerService, times(2)).transfer(customer, req, "trf-key-1");
    }

    @Test
    void retriesOnMysqlError1213WrappedExceptionAndStopsAfterMaxAttempts() {
        TransferRequest req = new TransferRequest(5L, 6L, new BigDecimal("100.00"), "Deadlock 1213");
        RuntimeException wrapped1213 = new RuntimeException(
                "Wrapped DB error",
                new SQLException("Deadlock found when trying to get lock", "40001", 1213));

        when(ledgerService.transfer(customer, req, "trf-key-1213")).thenThrow(wrapped1213);

        assertThatThrownBy(() -> facade.transfer(customer, req, "trf-key-1213"))
                .isSameAs(wrapped1213);

        verify(ledgerService, times(LedgerOperationFacade.MAX_DEADLOCK_ATTEMPTS))
                .transfer(customer, req, "trf-key-1213");
    }

    @Test
    void recoversCommittedResponseInNewTransactionOnParallelDuplicateKeyCollision() {
        DepositRequest req = new DepositRequest(5L, new BigDecimal("1000.00"), "Race deposit");
        TransactionResponse tx = new TransactionResponse(
                20L, "TXN-DEP-20", TransactionType.DEPOSIT, null, 2L, "Race deposit", Instant.now(), List.of());
        IdempotentResult<TransactionResponse> replayed = new IdempotentResult<>(201, tx, true);

        when(ledgerService.deposit(admin, req, "dep-race-key"))
                .thenThrow(new DataIntegrityViolationException("Duplicate entry for uq_idempotency_user_key"));
        when(idempotencyService.findCommittedResponseInNewTransaction(
                2L, "dep-race-key", LedgerService.OP_DEPOSIT, req, TransactionResponse.class))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(replayed));

        IdempotentResult<TransactionResponse> result = facade.deposit(admin, req, "dep-race-key");

        assertThat(result.replayed()).isTrue();
        assertThat(result.body().referenceId()).isEqualTo("TXN-DEP-20");
    }

    @Test
    void propagatesConflictWhenParallelDuplicateKeyHasDifferentPayload() {
        DepositRequest req = new DepositRequest(5L, new BigDecimal("2000.00"), "Tampered");

        when(ledgerService.deposit(admin, req, "dep-mismatch-key"))
                .thenThrow(new DataIntegrityViolationException("Duplicate entry"));
        when(idempotencyService.findCommittedResponseInNewTransaction(
                2L, "dep-mismatch-key", LedgerService.OP_DEPOSIT, req, TransactionResponse.class))
                .thenThrow(new ConflictException("Idempotency-Key was already used with a different request payload."));

        assertThatThrownBy(() -> facade.deposit(admin, req, "dep-mismatch-key"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("different request payload");
    }

    @Test
    void rethrowsOriginalDataIntegrityViolationWhenNoIdempotencyRecordExists() {
        DepositRequest req = new DepositRequest(5L, new BigDecimal("500.00"), "Other constraint");
        DataIntegrityViolationException dbEx = new DataIntegrityViolationException("Other unique constraint");

        when(ledgerService.deposit(admin, req, "dep-other-key")).thenThrow(dbEx);
        when(idempotencyService.findCommittedResponseInNewTransaction(
                2L, "dep-other-key", LedgerService.OP_DEPOSIT, req, TransactionResponse.class))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> facade.deposit(admin, req, "dep-other-key"))
                .isSameAs(dbEx);
    }
}