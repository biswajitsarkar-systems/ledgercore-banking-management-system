package io.github.biswajitsarkarsystems.ledgercore.ledger.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountType;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.EntryDirection;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.LedgerEntry;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.LedgerTransaction;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.TransactionType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Page;
import io.github.biswajitsarkarsystems.ledgercore.common.money.StrictStringMoneyDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class LedgerDtos {

    private LedgerDtos() {
    }

    public record DepositRequest(
            @NotNull(message = "Target account ID is required")
            Long accountId,

            @NotNull(message = "Amount is required")
            @DecimalMin(value = "0.0001", message = "Amount must be greater than 0.0000 INR")
            @Digits(integer = 15, fraction = 4, message = "Amount supports up to 15 integer digits and 4 decimals")
            @JsonDeserialize(using = StrictStringMoneyDeserializer.class)
            BigDecimal amount,

            @Size(max = 255, message = "Description must be at most 255 characters")
            String description) {
    }

    public record WithdrawalRequest(
            @NotNull(message = "Source account ID is required")
            Long accountId,

            @NotNull(message = "Amount is required")
            @DecimalMin(value = "0.0001", message = "Amount must be greater than 0.0000 INR")
            @Digits(integer = 15, fraction = 4, message = "Amount supports up to 15 integer digits and 4 decimals")
            @JsonDeserialize(using = StrictStringMoneyDeserializer.class)
            BigDecimal amount,

            @Size(max = 255, message = "Description must be at most 255 characters")
            String description) {
    }

    public record TransferRequest(
            @NotNull(message = "Source account ID is required")
            Long sourceAccountId,

            @NotNull(message = "Destination account ID is required")
            Long destinationAccountId,

            @NotNull(message = "Amount is required")
            @DecimalMin(value = "0.0001", message = "Amount must be greater than 0.0000 INR")
            @Digits(integer = 15, fraction = 4, message = "Amount supports up to 15 integer digits and 4 decimals")
            @JsonDeserialize(using = StrictStringMoneyDeserializer.class)
            BigDecimal amount,

            @Size(max = 255, message = "Description must be at most 255 characters")
            String description) {
    }

    public record ReversalRequest(
            @NotBlank(message = "Reversal reason is required")
            @Size(max = 255, message = "Reversal reason must be at most 255 characters")
            String reason) {
    }

    public record LedgerEntryResponse(
            Long id,
            Long accountId,
            String accountNumber,
            EntryDirection direction,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal amount,
            String currency,
            Instant createdAt) {

        public static LedgerEntryResponse from(LedgerEntry entry) {
            return new LedgerEntryResponse(
                    entry.getId(),
                    entry.getAccount().getId(),
                    entry.getAccount().getAccountNumber(),
                    entry.getDirection(),
                    entry.getAmount(),
                    entry.getCurrency(),
                    entry.getCreatedAt());
        }
    }

    public record TransactionResponse(
            Long id,
            String referenceId,
            TransactionType type,
            Long reversesTransactionId,
            Long initiatedByUserId,
            String description,
            Instant createdAt,
            List<LedgerEntryResponse> entries) {

        public static TransactionResponse from(LedgerTransaction tx, List<LedgerEntry> entries) {
            Long reversesId = tx.getReversesTransaction() != null ? tx.getReversesTransaction().getId() : null;
            List<LedgerEntryResponse> entryDtos = entries.stream()
                    .map(LedgerEntryResponse::from)
                    .toList();
            return new TransactionResponse(
                    tx.getId(),
                    tx.getReferenceId(),
                    tx.getType(),
                    reversesId,
                    tx.getInitiatedBy().getId(),
                    tx.getDescription(),
                    tx.getCreatedAt(),
                    entryDtos);
        }
    }

    public record PagedTransactionsResponse(
            List<TransactionResponse> content,
            int page,
            int size,
            long totalElements,
            int totalPages,
            boolean last) {

        public static PagedTransactionsResponse from(Page<TransactionResponse> pageData) {
            return new PagedTransactionsResponse(
                    pageData.getContent(),
                    pageData.getNumber(),
                    pageData.getSize(),
                    pageData.getTotalElements(),
                    pageData.getTotalPages(),
                    pageData.isLast());
        }
    }

    public record AccountLedgerEntryResponse(
            Long entryId,
            Long transactionId,
            String referenceId,
            TransactionType transactionType,
            EntryDirection direction,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal amount,
            String currency,
            String description,
            Instant createdAt) {

        public static AccountLedgerEntryResponse from(LedgerEntry entry) {
            LedgerTransaction tx = entry.getTransaction();
            return new AccountLedgerEntryResponse(
                    entry.getId(),
                    tx.getId(),
                    tx.getReferenceId(),
                    tx.getType(),
                    entry.getDirection(),
                    entry.getAmount(),
                    entry.getCurrency(),
                    tx.getDescription(),
                    entry.getCreatedAt());
        }
    }

    public record PagedLedgerEntriesResponse(
            List<AccountLedgerEntryResponse> content,
            int page,
            int size,
            long totalElements,
            int totalPages,
            boolean last) {

        public static PagedLedgerEntriesResponse from(Page<AccountLedgerEntryResponse> pageData) {
            return new PagedLedgerEntriesResponse(
                    pageData.getContent(),
                    pageData.getNumber(),
                    pageData.getSize(),
                    pageData.getTotalElements(),
                    pageData.getTotalPages(),
                    pageData.isLast());
        }
    }

    public record AccountDiscrepancy(
            Long accountId,
            String accountNumber,
            AccountType accountType,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal storedBalance,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal ledgerComputedBalance,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal discrepancy) {
    }

    public record ReconciliationReportResponse(
            boolean balanced,
            Instant checkedAt,
            String currency,
            long totalAccountsChecked,
            long totalTransactions,
            long totalLedgerEntries,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal globalLedgerSignedSum,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal globalAccountsBalanceSum,
            boolean globalLedgerZeroSum,
            boolean globalAccountsZeroSum,
            List<AccountDiscrepancy> discrepancies) {
    }
}