package io.github.biswajitsarkarsystems.ledgercore.ledger.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountStatus;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class DashboardDtos {

    private DashboardDtos() {
    }

    public record AccountDailyLimitSummary(
            Long accountId,
            String accountNumber,
            AccountType type,
            AccountStatus status,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal balance,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal dailyLimit,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal dailyLimitUsed,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal dailyLimitRemaining,
            double utilizationPercent) {
    }

    public record CashflowPoint(
            String date,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal inflow,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal outflow,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal net) {
    }

    public record DashboardStatsResponse(
            String currency,
            String businessTimezone,
            String businessDate,
            Instant computedAt,
            int totalAccounts,
            int activeAccounts,
            int frozenAccounts,
            int closedAccounts,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal totalBalance,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal totalDailyLimit,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal totalDailyLimitUsed,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal totalDailyLimitRemaining,
            double dailyLimitUtilizationPercent,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal periodInflow,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal periodOutflow,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            BigDecimal periodNetCashflow,
            List<AccountDailyLimitSummary> accounts,
            List<CashflowPoint> cashflowSeries) {
    }
}