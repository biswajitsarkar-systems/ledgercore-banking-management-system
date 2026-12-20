package io.github.biswajitsarkarsystems.ledgercore.ledger.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.biswajitsarkarsystems.ledgercore.common.exception.ConflictException;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.IdempotencyKey;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.DepositRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.IdempotencyKeyRepository;
import io.github.biswajitsarkarsystems.ledgercore.ledger.service.IdempotencyService.IdempotentResult;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class IdempotencyServiceTest {

    @Mock
    private IdempotencyKeyRepository repository;

    private ObjectMapper objectMapper;
    private IdempotencyService idempotencyService;
    private User user;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builder().build();
        idempotencyService = new IdempotencyService(repository, objectMapper);
        user = new User("biswajit", "biswajit@example.com", "hash", "Biswajit Sarkar", UserRole.CUSTOMER, true);
        ReflectionTestUtils.setField(user, "id", 10L);
    }

    @Test
    void executesActionAndPersistsSerializedResponseForNewKey() {
        DepositRequest request = new DepositRequest(5L, new BigDecimal("1000.00"), "Initial deposit");
        when(repository.findLockedByUserIdAndIdempotencyKey(10L, "key-001")).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any(IdempotencyKey.class))).thenAnswer(inv -> inv.getArgument(0));
        when(repository.save(any(IdempotencyKey.class))).thenAnswer(inv -> inv.getArgument(0));

        AtomicInteger calls = new AtomicInteger();
        IdempotentResult<SampleResponse> result = idempotencyService.execute(
                user,
                "  key-001  ",
                "DEPOSIT",
                request,
                201,
                SampleResponse.class,
                () -> {
                    calls.incrementAndGet();
                    return new SampleResponse(99L, "TXN-DEP-123");
                });

        assertThat(calls.get()).isEqualTo(1);
        assertThat(result.replayed()).isFalse();
        assertThat(result.httpStatus()).isEqualTo(201);
        assertThat(result.body()).isEqualTo(new SampleResponse(99L, "TXN-DEP-123"));
        verify(repository).saveAndFlush(any(IdempotencyKey.class));
        verify(repository).save(any(IdempotencyKey.class));
    }

    @Test
    void replaysStoredResponseWithoutReExecutingActionWhenHashMatches() {
        DepositRequest request = new DepositRequest(5L, new BigDecimal("1000.00"), "Initial deposit");
        String hash = idempotencyService.hashRequest("DEPOSIT", request);
        IdempotencyKey existing = new IdempotencyKey(user, "key-002", hash);
        existing.complete(201, objectMapper.writeValueAsString(new SampleResponse(42L, "TXN-DEP-42")));

        when(repository.findLockedByUserIdAndIdempotencyKey(10L, "key-002")).thenReturn(Optional.of(existing));

        AtomicInteger calls = new AtomicInteger();
        IdempotentResult<SampleResponse> result = idempotencyService.execute(
                user,
                "key-002",
                "DEPOSIT",
                request,
                201,
                SampleResponse.class,
                () -> {
                    calls.incrementAndGet();
                    return new SampleResponse(999L, "SHOULD-NOT-RUN");
                });

        assertThat(calls.get()).isZero();
        assertThat(result.replayed()).isTrue();
        assertThat(result.httpStatus()).isEqualTo(201);
        assertThat(result.body()).isEqualTo(new SampleResponse(42L, "TXN-DEP-42"));
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void throwsConflictWhenSameKeyIsReusedWithDifferentPayload() {
        DepositRequest originalRequest = new DepositRequest(5L, new BigDecimal("1000.00"), "Initial");
        DepositRequest mutatedRequest = new DepositRequest(5L, new BigDecimal("2000.00"), "Initial");
        IdempotencyKey existing = new IdempotencyKey(
                user, "key-003", idempotencyService.hashRequest("DEPOSIT", originalRequest));
        existing.complete(201, "{\"id\":1,\"referenceId\":\"TXN-1\"}");

        when(repository.findLockedByUserIdAndIdempotencyKey(10L, "key-003")).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> idempotencyService.execute(
                user, "key-003", "DEPOSIT", mutatedRequest, 201, SampleResponse.class,
                () -> new SampleResponse(2L, "TXN-2")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("different request payload");
    }

    @Test
    void rejectsBlankIdempotencyKey() {
        DepositRequest request = new DepositRequest(5L, new BigDecimal("500.00"), "Test");

        assertThatThrownBy(() -> idempotencyService.execute(
                user, "   ", "DEPOSIT", request, 201, SampleResponse.class,
                () -> new SampleResponse(1L, "TXN-1")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Idempotency-Key");
    }

    record SampleResponse(Long id, String referenceId) {
    }
}