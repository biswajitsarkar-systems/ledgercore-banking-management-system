package io.github.biswajitsarkarsystems.ledgercore.ledger.web;

import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.ReconciliationReportResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.ReversalRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.TransactionResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.service.IdempotencyService.IdempotentResult;
import io.github.biswajitsarkarsystems.ledgercore.ledger.service.LedgerOperationFacade;
import io.github.biswajitsarkarsystems.ledgercore.ledger.service.LedgerReconciliationService;
import io.github.biswajitsarkarsystems.ledgercore.security.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminLedgerController {

    private final LedgerOperationFacade ledgerOperationFacade;
    private final LedgerReconciliationService ledgerReconciliationService;

    public AdminLedgerController(
            LedgerOperationFacade ledgerOperationFacade,
            LedgerReconciliationService ledgerReconciliationService) {
        this.ledgerOperationFacade = ledgerOperationFacade;
        this.ledgerReconciliationService = ledgerReconciliationService;
    }

    @PostMapping("/transactions/{transactionId}/reverse")
    public ResponseEntity<TransactionResponse> reverseTransaction(
            @PathVariable Long transactionId,
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestHeader(value = LedgerController.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody ReversalRequest request) {
        IdempotentResult<TransactionResponse> result = ledgerOperationFacade.reverseTransaction(
                transactionId, principal, request, idempotencyKey);
        return ResponseEntity.status(result.httpStatus())
                .header(LedgerController.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(result.body());
    }

    @GetMapping({"/reconciliation", "/ledger/reconciliation"})
    public ResponseEntity<ReconciliationReportResponse> reconcileLedger() {
        return ResponseEntity.ok(ledgerReconciliationService.reconcile());
    }
}