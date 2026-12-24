package io.github.biswajitsarkarsystems.ledgercore.account.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.Account;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountStatus;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;

public final class AccountDtos {

    private AccountDtos() {
    }

    public record CreateAccountRequest(
            @NotNull(message = "Account type is required")
            AccountType type,

            @DecimalMin(value = "0.0000", message = "Daily limit must be non-negative")
            @Digits(integer = 15, fraction = 4, message = "Daily limit supports up to 15 integer digits and 4 decimals")
            BigDecimal dailyLimit) {
    }

    public record UpdateDailyLimitRequest(
            @NotNull(message = "Daily limit is required")
            @DecimalMin(value = "0.0000", message = "Daily limit must be non-negative")
            @Digits(integer = 15, fraction = 4, message = "Daily limit supports up to 15 integer digits and 4 decimals")
            BigDecimal dailyLimit) {
    }

    public record UpdateAccountStatusRequest(
            @NotNull(message = "Target account status is required")
            AccountStatus status) {
    }

    public record AccountResponse(
            Long id,
            String accountNumber,
            Long ownerUserId,
            AccountType type,
            String currency,
            AccountStatus status,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal balance,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal dailyLimit,
            Instant createdAt,
            Instant updatedAt) {

        public static AccountResponse from(Account account) {
            return new AccountResponse(
                    account.getId(),
                    account.getAccountNumber(),
                    account.getOwner().getId(),
                    account.getType(),
                    account.getCurrency(),
                    account.getStatus(),
                    account.getBalance(),
                    account.getDailyLimit(),
                    account.getCreatedAt(),
                    account.getUpdatedAt());
        }
    }
}