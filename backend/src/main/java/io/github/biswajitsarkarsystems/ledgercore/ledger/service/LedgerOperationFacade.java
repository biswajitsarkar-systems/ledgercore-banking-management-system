package io.github.biswajitsarkarsystems.ledgercore.ledger.service;

import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.DepositRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.ReversalRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.TransactionResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.TransferRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.WithdrawalRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.service.IdempotencyService.IdempotentResult;
import io.github.biswajitsarkarsystems.ledgercore.security.AuthenticatedUser;
import java.sql.SQLException;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongConsumer;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;

/**
 * Non-transactional facade executing money-movement transactions with:
 * 1. Jittered retry on MySQL InnoDB deadlock (error 1213) / PessimisticLockingFailureException.
 * 2. REQUIRES_NEW committed-response recovery when parallel same-key requests collide on UNIQUE(user_id, idempotency_key).
 */
@Service
public class LedgerOperationFacade {

    static final int MAX_DEADLOCK_ATTEMPTS = 4;
    private static final int MYSQL_DEADLOCK_ERROR_CODE = 1213;
    private static final String SQLSTATE_SERIALIZATION_FAILURE = "40001";
    private static final long[] IDEMPOTENCY_POLL_DELAYS_MS = {25L, 50L, 100L, 150L, 200L};

    private final LedgerService ledgerService;
    private final LedgerReversalService ledgerReversalService;
    private final IdempotencyService idempotencyService;
    private final LongConsumer sleeper;

    @Autowired
    public LedgerOperationFacade(
            LedgerService ledgerService,
            LedgerReversalService ledgerReversalService,
            IdempotencyService idempotencyService) {
        this(ledgerService, ledgerReversalService, idempotencyService, LedgerOperationFacade::sleepQuietly);
    }

    LedgerOperationFacade(
            LedgerService ledgerService,
            LedgerReversalService ledgerReversalService,
            IdempotencyService idempotencyService,
            LongConsumer sleeper) {
        this.ledgerService = ledgerService;
        this.ledgerReversalService = ledgerReversalService;
        this.idempotencyService = idempotencyService;
        this.sleeper = sleeper;
    }

    public IdempotentResult<TransactionResponse> deposit(
            AuthenticatedUser principal,
            DepositRequest request,
            String idempotencyKey) {
        return executeWithRecovery(
                principal,
                idempotencyKey,
                LedgerService.OP_DEPOSIT,
                request,
                () -> ledgerService.deposit(principal, request, idempotencyKey));
    }

    public IdempotentResult<TransactionResponse> withdraw(
            AuthenticatedUser principal,
            WithdrawalRequest request,
            String idempotencyKey) {
        return executeWithRecovery(
                principal,
                idempotencyKey,
                LedgerService.OP_WITHDRAWAL,
                request,
                () -> ledgerService.withdraw(principal, request, idempotencyKey));
    }

    public IdempotentResult<TransactionResponse> transfer(
            AuthenticatedUser principal,
            TransferRequest request,
            String idempotencyKey) {
        return executeWithRecovery(
                principal,
                idempotencyKey,
                LedgerService.OP_TRANSFER,
                request,
                () -> ledgerService.transfer(principal, request, idempotencyKey));
    }

    public IdempotentResult<TransactionResponse> reverseTransaction(
            Long transactionId,
            AuthenticatedUser principal,
            ReversalRequest request,
            String idempotencyKey) {
        String operation = "POST /api/v1/admin/transactions/" + transactionId + "/reverse";
        return executeWithRecovery(
                principal,
                idempotencyKey,
                operation,
                request,
                () -> ledgerReversalService.reverseTransaction(transactionId, principal, request, idempotencyKey));
    }

    private IdempotentResult<TransactionResponse> executeWithRecovery(
            AuthenticatedUser principal,
            String idempotencyKey,
            String operation,
            Object requestPayload,
            Supplier<IdempotentResult<TransactionResponse>> transactionalCall) {
        int attempt = 0;
        while (true) {
            attempt++;
            try {
                return transactionalCall.get();
            } catch (DataIntegrityViolationException ex) {
                Optional<IdempotentResult<TransactionResponse>> recovered = recoverCommittedResponse(
                        principal, idempotencyKey, operation, requestPayload);
                if (recovered.isPresent()) {
                    return recovered.get();
                }
                throw ex;
            } catch (RuntimeException ex) {
                if (isRetryableDeadlock(ex) && attempt < MAX_DEADLOCK_ATTEMPTS) {
                    long jitterMs = ThreadLocalRandom.current().nextLong(10L, 45L);
                    sleeper.accept(25L * attempt + jitterMs);
                    continue;
                }
                throw ex;
            }
        }
    }

    private Optional<IdempotentResult<TransactionResponse>> recoverCommittedResponse(
            AuthenticatedUser principal,
            String idempotencyKey,
            String operation,
            Object requestPayload) {
        if (principal == null || idempotencyKey == null || idempotencyKey.isBlank()) {
            return Optional.empty();
        }
        for (long delayMs : IDEMPOTENCY_POLL_DELAYS_MS) {
            Optional<IdempotentResult<TransactionResponse>> found =
                    idempotencyService.findCommittedResponseInNewTransaction(
                            principal.id(),
                            idempotencyKey,
                            operation,
                            requestPayload,
                            TransactionResponse.class);
            if (found.isPresent()) {
                return found;
            }
            sleeper.accept(delayMs);
        }
        return idempotencyService.findCommittedResponseInNewTransaction(
                principal.id(),
                idempotencyKey,
                operation,
                requestPayload,
                TransactionResponse.class);
    }

    private boolean isRetryableDeadlock(Throwable throwable) {
        Throwable cursor = throwable;
        while (cursor != null) {
            if (cursor instanceof PessimisticLockingFailureException) {
                return true;
            }
            if (cursor instanceof SQLException sqlEx) {
                if (sqlEx.getErrorCode() == MYSQL_DEADLOCK_ERROR_CODE
                        || SQLSTATE_SERIALIZATION_FAILURE.equals(sqlEx.getSQLState())) {
                    return true;
                }
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}