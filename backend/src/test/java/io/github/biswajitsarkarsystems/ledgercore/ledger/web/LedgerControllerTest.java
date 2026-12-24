package io.github.biswajitsarkarsystems.ledgercore.ledger.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.EntryDirection;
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
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;

@ExtendWith(MockitoExtension.class)
class LedgerControllerTest {

    @Mock
    private LedgerOperationFacade ledgerOperationFacade;

    @Mock
    private LedgerService ledgerService;

    @Mock
    private TransactionSearchService transactionSearchService;

    private LedgerController controller;
    private AuthenticatedUser admin;
    private AuthenticatedUser customer;

    @BeforeEach
    void setUp() {
        controller = new LedgerController(ledgerOperationFacade, ledgerService, transactionSearchService);
        admin = new AuthenticatedUser(2L, "admin", "admin@ledgercore.local", UserRole.ADMIN);
        customer = new AuthenticatedUser(10L, "biswajit", "biswajit@example.com", UserRole.CUSTOMER);
    }

    @Test
    void depositSetsStatusAndIdempotencyReplayedHeaderForFreshAndReplayedRequests() {
        DepositRequest request = new DepositRequest(5L, new BigDecimal("1000.00"), "Cash");
        TransactionResponse body = new TransactionResponse(
                1L, "TXN-DEP-1", TransactionType.DEPOSIT, null, 2L, "Cash", Instant.now(), List.of());

        when(ledgerOperationFacade.deposit(admin, request, "key-1"))
                .thenReturn(new IdempotentResult<>(201, body, false))
                .thenReturn(new IdempotentResult<>(201, body, true));

        ResponseEntity<TransactionResponse> first = controller.deposit(admin, "key-1", request);
        ResponseEntity<TransactionResponse> replay = controller.deposit(admin, "key-1", request);

        assertThat(first.getStatusCode().value()).isEqualTo(201);
        assertThat(first.getHeaders().getFirst(LedgerController.IDEMPOTENCY_REPLAYED_HEADER)).isEqualTo("false");
        assertThat(replay.getStatusCode().value()).isEqualTo(201);
        assertThat(replay.getHeaders().getFirst(LedgerController.IDEMPOTENCY_REPLAYED_HEADER)).isEqualTo("true");
        assertThat(replay.getBody()).isEqualTo(body);
    }

    @Test
    void withdrawAndTransferDelegateThroughFacadeWithIdempotencyHeader() {
        WithdrawalRequest wReq = new WithdrawalRequest(5L, new BigDecimal("250.00"), "ATM");
        TransferRequest tReq = new TransferRequest(5L, 6L, new BigDecimal("500.00"), "Rent");
        TransactionResponse wBody = new TransactionResponse(
                2L, "TXN-WDR-2", TransactionType.WITHDRAWAL, null, 10L, "ATM", Instant.now(), List.of());
        TransactionResponse tBody = new TransactionResponse(
                3L, "TXN-TRF-3", TransactionType.TRANSFER, null, 10L, "Rent", Instant.now(), List.of());

        when(ledgerOperationFacade.withdraw(customer, wReq, "w-key"))
                .thenReturn(new IdempotentResult<>(201, wBody, false));
        when(ledgerOperationFacade.transfer(customer, tReq, "t-key"))
                .thenReturn(new IdempotentResult<>(201, tBody, false));

        ResponseEntity<TransactionResponse> wResp = controller.withdraw(customer, "w-key", wReq);
        ResponseEntity<TransactionResponse> tResp = controller.transfer(customer, "t-key", tReq);

        assertThat(wResp.getBody().referenceId()).isEqualTo("TXN-WDR-2");
        assertThat(tResp.getBody().referenceId()).isEqualTo("TXN-TRF-3");
        verify(ledgerOperationFacade).withdraw(customer, wReq, "w-key");
        verify(ledgerOperationFacade).transfer(customer, tReq, "t-key");
    }

    @Test
    void searchTransactionsDelegatesAllFilters() {
        Instant from = Instant.parse("2026-12-01T00:00:00Z");
        Instant to = Instant.parse("2026-12-24T23:59:59Z");
        PagedTransactionsResponse paged = new PagedTransactionsResponse(List.of(), 0, 20, 0, 0, true);

        when(transactionSearchService.search(
                customer, "rent", TransactionType.TRANSFER, 5L, from, to,
                new BigDecimal("100.00"), new BigDecimal("5000.00"), 0, 20, "createdAt", "desc"))
                .thenReturn(paged);

        ResponseEntity<PagedTransactionsResponse> response = controller.searchTransactions(
                customer, "rent", TransactionType.TRANSFER, 5L, from, to,
                new BigDecimal("100.00"), new BigDecimal("5000.00"), 0, 20, "createdAt", "desc");

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isEqualTo(paged);
    }

    @Test
    void getAccountLedgerEntriesMapsPagedResponseAndValidatesBounds() {
        AccountLedgerEntryResponse row = new AccountLedgerEntryResponse(
                11L, 1L, "TXN-DEP-1", TransactionType.DEPOSIT, EntryDirection.CREDIT,
                new BigDecimal("1000.0000"), "INR", "Cash", Instant.now());

        when(ledgerService.getAccountLedgerEntries(5L, customer, PageRequest.of(0, 20)))
                .thenReturn(new PageImpl<>(List.of(row), PageRequest.of(0, 20), 1));

        ResponseEntity<PagedLedgerEntriesResponse> response =
                controller.getAccountLedgerEntries(5L, customer, 0, 20);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().content()).hasSize(1);
        assertThat(response.getBody().totalElements()).isEqualTo(1);
        assertThat(response.getBody().last()).isTrue();

        assertThatThrownBy(() -> controller.getAccountLedgerEntries(5L, customer, -1, 20))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Page index");

        assertThatThrownBy(() -> controller.getAccountLedgerEntries(5L, customer, 0, 101))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Page size");
    }
}