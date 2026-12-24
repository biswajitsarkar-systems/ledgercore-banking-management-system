package io.github.biswajitsarkarsystems.ledgercore.account.web;

import io.github.biswajitsarkarsystems.ledgercore.account.dto.AccountDtos.AccountResponse;
import io.github.biswajitsarkarsystems.ledgercore.account.dto.AccountDtos.CreateAccountRequest;
import io.github.biswajitsarkarsystems.ledgercore.account.dto.AccountDtos.UpdateAccountStatusRequest;
import io.github.biswajitsarkarsystems.ledgercore.account.service.AccountService;
import io.github.biswajitsarkarsystems.ledgercore.security.AuthenticatedUser;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/accounts")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @PostMapping
    public ResponseEntity<AccountResponse> createAccount(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody CreateAccountRequest request) {
        AccountResponse created = accountService.createAccount(principal.id(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    public ResponseEntity<List<AccountResponse>> getMyAccounts(
            @AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(accountService.getMyAccounts(principal.id()));
    }

    @GetMapping("/{accountId}")
    public ResponseEntity<AccountResponse> getAccountById(
            @PathVariable Long accountId,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(accountService.getAccountById(accountId, principal));
    }

    @PatchMapping("/{accountId}/status")
    public ResponseEntity<AccountResponse> updateAccountStatus(
            @PathVariable Long accountId,
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody UpdateAccountStatusRequest request) {
        return ResponseEntity.ok(accountService.updateAccountStatus(accountId, request.status(), principal));
    }

    @PostMapping("/{accountId}/close")
    public ResponseEntity<AccountResponse> closeAccount(
            @PathVariable Long accountId,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(accountService.closeAccount(accountId, principal));
    }
}