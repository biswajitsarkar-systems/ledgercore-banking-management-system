package io.github.biswajitsarkarsystems.ledgercore.common.money;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountStatus;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountType;
import io.github.biswajitsarkarsystems.ledgercore.account.dto.AccountDtos.AccountResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.EntryDirection;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.LedgerEntryResponse;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import io.github.biswajitsarkarsystems.ledgercore.account.dto.AccountDtos.UpdateDailyLimitRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.TransferRequest;
import tools.jackson.core.JacksonException;

class MoneyJsonSerializationTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    @Test
    void accountResponseSerializesMoneyFieldsStrictlyAsStrings() {
        AccountResponse response = new AccountResponse(
                5L,
                "LC-CHK-123456789012",
                10L,
                AccountType.CHECKING,
                "INR",
                AccountStatus.ACTIVE,
                new BigDecimal("1250.5000"),
                new BigDecimal("50000.0000"),
                Instant.parse("2026-12-24T10:00:00Z"),
                Instant.parse("2026-12-24T10:00:00Z"));

        String json = objectMapper.writeValueAsString(response);

        assertThat(json).contains("\"balance\":\"1250.5000\"");
        assertThat(json).contains("\"dailyLimit\":\"50000.0000\"");
    }

    @Test
    void ledgerEntryResponseRoundTripsStringMoneyWithoutPrecisionLoss() {
        LedgerEntryResponse original = new LedgerEntryResponse(
                99L,
                5L,
                "LC-CHK-123456789012",
                EntryDirection.CREDIT,
                new BigDecimal("999999999999999.1234"),
                "INR",
                Instant.parse("2026-12-24T10:00:00Z"));

        String json = objectMapper.writeValueAsString(original);
        assertThat(json).contains("\"amount\":\"999999999999999.1234\"");

        LedgerEntryResponse deserialized = objectMapper.readValue(json, LedgerEntryResponse.class);
        assertThat(deserialized.amount()).isEqualByComparingTo("999999999999999.1234");
    }

    @Test
    void transferRequestAcceptsStringAmountAndRejectsJsonNumber() {
        TransferRequest valid = objectMapper.readValue(
                "{\"sourceAccountId\":1,\"destinationAccountId\":2,\"amount\":\"100.5000\"}",
                TransferRequest.class);
        assertThat(valid.amount()).isEqualByComparingTo("100.5000");

        assertThatThrownBy(() -> objectMapper.readValue(
                "{\"sourceAccountId\":1,\"destinationAccountId\":2,\"amount\":100.50}",
                TransferRequest.class))
                .isInstanceOf(JacksonException.class);
    }

    @Test
    void updateDailyLimitRequestAllowsZeroStringAndRejectsJsonNumber() {
        UpdateDailyLimitRequest zero = objectMapper.readValue(
                "{\"dailyLimit\":\"0.0000\"}",
                UpdateDailyLimitRequest.class);
        assertThat(zero.dailyLimit()).isEqualByComparingTo("0.0000");

        assertThatThrownBy(() -> objectMapper.readValue(
                "{\"dailyLimit\":50000}",
                UpdateDailyLimitRequest.class))
                .isInstanceOf(JacksonException.class);
    }
}