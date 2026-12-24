package io.github.biswajitsarkarsystems.ledgercore.ledger.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.TransactionType;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.ReconciliationReportResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.ReversalRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.TransactionResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.service.IdempotencyService.IdempotentResult;
import io.github.biswajitsarkarsystems.ledgercore.ledger.service.LedgerOperationFacade;
import io.github.biswajitsarkarsystems.ledgercore.ledger.service.LedgerReconciliationService;
import io.github.biswajitsarkarsystems.ledgercore.security.AuthenticatedUser;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

@ExtendWith(MockitoExtension.class)
class AdminLedgerControllerTest {

    @Mock
    private LedgerOperationFacade ledgerOperationFacade;

    @Mock
    private LedgerReconciliationService ledgerReconciliationService;

    private AdminLedgerController controller;
    private AuthenticatedUser admin;

    @BeforeEach
    void setUp() {
        controller = new AdminLedgerController(ledgerOperationFacade, ledgerReconciliationService);
        admin = new AuthenticatedUser(2L, "admin", "admin@ledgercore.local", UserRole.ADMIN);
    }

    @Test
    void reverseTransactionDelegatesThroughFacadeAndSetsReplayHeader() {
        ReversalRequest request = new ReversalRequest("Dispute verified");
        TransactionResponse body = new TransactionResponse(
                55L, "TXN-REV-55", TransactionType.REVERSAL, 10L, 2L, "Dispute verified", Instant.now(), List.of());

        when(ledgerOperationFacade.reverseTransaction(10L, admin, request, "rev-key-1"))
                .thenReturn(new IdempotentResult<>(201, body, false))
                .thenReturn(new IdempotentResult<>(201, body, true));

        ResponseEntity<TransactionResponse> first = controller.reverseTransaction(10L, admin, "rev-key-1", request);
        ResponseEntity<TransactionResponse> replay = controller.reverseTransaction(10L, admin, "rev-key-1", request);

        assertThat(first.getStatusCode().value()).isEqualTo(201);
        assertThat(first.getHeaders().getFirst(LedgerController.IDEMPOTENCY_REPLAYED_HEADER)).isEqualTo("false");
        assertThat(replay.getHeaders().getFirst(LedgerController.IDEMPOTENCY_REPLAYED_HEADER)).isEqualTo("true");
        assertThat(replay.getBody()).isEqualTo(body);
    }

    @Test
    void reconcileLedgerReturnsReportFromService() {
        ReconciliationReportResponse report = new ReconciliationReportResponse(
                true, Instant.now(), "INR", 3L, 2L, 4L,
                BigDecimal.ZERO, BigDecimal.ZERO, true, true, List.of());
        when(ledgerReconciliationService.reconcile()).thenReturn(report);

        ResponseEntity<ReconciliationReportResponse> response = controller.reconcileLedger();

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isEqualTo(report);
        verify(ledgerReconciliationService).reconcile();
    }
}