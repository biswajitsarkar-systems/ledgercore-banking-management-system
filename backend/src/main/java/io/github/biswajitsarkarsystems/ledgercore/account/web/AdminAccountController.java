package io.github.biswajitsarkarsystems.ledgercore.account.web;

import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountStatus;
import io.github.biswajitsarkarsystems.ledgercore.account.dto.AccountDtos.AccountResponse;
import io.github.biswajitsarkarsystems.ledgercore.account.dto.AccountDtos.UpdateDailyLimitRequest;
import io.github.biswajitsarkarsystems.ledgercore.account.service.AccountService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/accounts")
@PreAuthorize("hasRole('ADMIN')")
public class AdminAccountController {

    private final AccountService accountService;

    public AdminAccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @GetMapping
    public ResponseEntity<List<AccountResponse>> listAllAccounts(
            @RequestParam(required = false) AccountStatus status) {
        return ResponseEntity.ok(accountService.listAllCustomerAccounts(status));
    }

    @PostMapping("/{accountId}/freeze")
    public ResponseEntity<AccountResponse> freezeAccount(@PathVariable Long accountId) {
        return ResponseEntity.ok(accountService.freezeAccount(accountId));
    }

    @PostMapping("/{accountId}/unfreeze")
    public ResponseEntity<AccountResponse> unfreezeAccount(@PathVariable Long accountId) {
        return ResponseEntity.ok(accountService.unfreezeAccount(accountId));
    }

    @PatchMapping("/{accountId}/daily-limit")
    public ResponseEntity<AccountResponse> updateDailyLimit(
            @PathVariable Long accountId,
            @Valid @RequestBody UpdateDailyLimitRequest request) {
        return ResponseEntity.ok(accountService.updateDailyLimit(accountId, request));
    }
}