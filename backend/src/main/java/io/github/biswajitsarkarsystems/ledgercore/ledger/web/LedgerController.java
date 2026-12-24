package io.github.biswajitsarkarsystems.ledgercore.ledger.web;

import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.TransactionType;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.AccountLedgerEntryResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.DepositRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.PagedLedgerEntriesResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.PagedTransactionsResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.TransactionResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.TransferRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.WithdrawalRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.service.IdempotencyService.IdempotentResult;
import io.github.biswajitsarkarsystems.ledgercore.ledger.service.LedgerOperationFacade;
import io.github.biswajitsarkarsystems.ledgercore.ledger.service.LedgerService;
import io.github.biswajitsarkarsystems.ledgercore.ledger.service.TransactionSearchService;
import io.github.biswajitsarkarsystems.ledgercore.security.AuthenticatedUser;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.time.Instant;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class LedgerController {

    public static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    public static final String IDEMPOTENCY_REPLAYED_HEADER = "Idempotency-Replayed";
    private static final int MAX_PAGE_SIZE = 100;

    private final LedgerOperationFacade ledgerOperationFacade;
    private final LedgerService ledgerService;
    private final TransactionSearchService transactionSearchService;

    public LedgerController(
            LedgerOperationFacade ledgerOperationFacade,
            LedgerService ledgerService,
            TransactionSearchService transactionSearchService) {
        this.ledgerOperationFacade = ledgerOperationFacade;
        this.ledgerService = ledgerService;
        this.transactionSearchService = transactionSearchService;
    }

    @PostMapping("/deposits")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<TransactionResponse> deposit(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestHeader(value = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody DepositRequest request) {
        IdempotentResult<TransactionResponse> result =
                ledgerOperationFacade.deposit(principal, request, idempotencyKey);
        return toIdempotentResponse(result);
    }

    @PostMapping("/withdrawals")
    public ResponseEntity<TransactionResponse> withdraw(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestHeader(value = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody WithdrawalRequest request) {
        IdempotentResult<TransactionResponse> result =
                ledgerOperationFacade.withdraw(principal, request, idempotencyKey);
        return toIdempotentResponse(result);
    }

    @PostMapping("/transfers")
    public ResponseEntity<TransactionResponse> transfer(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestHeader(value = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody TransferRequest request) {
        IdempotentResult<TransactionResponse> result =
                ledgerOperationFacade.transfer(principal, request, idempotencyKey);
        return toIdempotentResponse(result);
    }

    @GetMapping("/transactions")
    public ResponseEntity<PagedTransactionsResponse> searchTransactions(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) TransactionType type,
            @RequestParam(required = false) Long accountId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) BigDecimal minAmount,
            @RequestParam(required = false) BigDecimal maxAmount,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir) {
        return ResponseEntity.ok(transactionSearchService.search(
                principal, q, type, accountId, from, to, minAmount, maxAmount, page, size, sortBy, sortDir));
    }

    @GetMapping("/transactions/{transactionId}")
    public ResponseEntity<TransactionResponse> getTransaction(
            @PathVariable Long transactionId,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(ledgerService.getTransaction(transactionId, principal));
    }

    @GetMapping("/accounts/{accountId}/ledger-entries")
    public ResponseEntity<PagedLedgerEntriesResponse> getAccountLedgerEntries(
            @PathVariable Long accountId,
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (page < 0) {
            throw new IllegalArgumentException("Page index must be 0 or greater.");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("Page size must be between 1 and " + MAX_PAGE_SIZE + ".");
        }

        Page<AccountLedgerEntryResponse> result = ledgerService.getAccountLedgerEntries(
                accountId, principal, PageRequest.of(page, size));
        return ResponseEntity.ok(PagedLedgerEntriesResponse.from(result));
    }

    private ResponseEntity<TransactionResponse> toIdempotentResponse(
            IdempotentResult<TransactionResponse> result) {
        return ResponseEntity.status(result.httpStatus())
                .header(IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(result.body());
    }
}