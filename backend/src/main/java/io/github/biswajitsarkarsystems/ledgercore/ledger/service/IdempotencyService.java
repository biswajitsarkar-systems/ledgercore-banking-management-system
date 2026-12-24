package io.github.biswajitsarkarsystems.ledgercore.ledger.service;

import io.github.biswajitsarkarsystems.ledgercore.common.exception.ConflictException;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.IdempotencyKey;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.IdempotencyKeyRepository;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
public class IdempotencyService {

    private final IdempotencyKeyRepository idempotencyKeyRepository;
    private final ObjectMapper objectMapper;

    public IdempotencyService(
            IdempotencyKeyRepository idempotencyKeyRepository,
            ObjectMapper objectMapper) {
        this.idempotencyKeyRepository = idempotencyKeyRepository;
        this.objectMapper = objectMapper;
    }

    public <T> IdempotentResult<T> execute(
            User user,
            String rawIdempotencyKey,
            String operation,
            Object requestPayload,
            int successStatus,
            Class<T> responseType,
            Supplier<T> action) {
        String key = validateKey(rawIdempotencyKey);
        String requestHash = hashRequest(operation, requestPayload);

        Optional<IdempotencyKey> existingOpt = idempotencyKeyRepository
                .findByUserIdAndIdempotencyKey(user.getId(), key);

        if (existingOpt.isPresent()) {
            IdempotencyKey existing = existingOpt.get();
            if (!existing.getRequestHash().equals(requestHash)) {
                throw new ConflictException(
                        "Idempotency-Key was already used with a different request payload.");
            }
            if (!existing.isCompleted()) {
                throw new ConflictException(
                        "A request with this Idempotency-Key is currently in progress.");
            }
            T cached = objectMapper.readValue(existing.getResponseBody(), responseType);
            return new IdempotentResult<>(existing.getHttpStatus(), cached, true);
        }

        IdempotencyKey record = new IdempotencyKey(user, key, requestHash);
        idempotencyKeyRepository.saveAndFlush(record);

        T result = action.get();
        String serialized = objectMapper.writeValueAsString(result);
        record.complete(successStatus, serialized);
        idempotencyKeyRepository.save(record);

        return new IdempotentResult<>(successStatus, result, false);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public <T> Optional<IdempotentResult<T>> findCommittedResponseInNewTransaction(
            Long userId,
            String rawIdempotencyKey,
            String operation,
            Object requestPayload,
            Class<T> responseType) {
        if (userId == null || rawIdempotencyKey == null || rawIdempotencyKey.isBlank()) {
            return Optional.empty();
        }
        String key = validateKey(rawIdempotencyKey);
        String requestHash = hashRequest(operation, requestPayload);

        Optional<IdempotencyKey> existingOpt = idempotencyKeyRepository
                .findByUserIdAndIdempotencyKey(userId, key);
        if (existingOpt.isEmpty()) {
            return Optional.empty();
        }

        IdempotencyKey existing = existingOpt.get();
        if (!existing.getRequestHash().equals(requestHash)) {
            throw new ConflictException(
                    "Idempotency-Key was already used with a different request payload.");
        }
        if (!existing.isCompleted()) {
            return Optional.empty();
        }

        T cached = objectMapper.readValue(existing.getResponseBody(), responseType);
        return Optional.of(new IdempotentResult<>(existing.getHttpStatus(), cached, true));
    }

    public String hashRequest(String operation, Object requestPayload) {
        String canonical = operation + "|" + objectMapper.writeValueAsString(requestPayload);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashBytes);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm is not available", ex);
        }
    }

    private String validateKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new IllegalArgumentException("Idempotency-Key header is required.");
        }
        String trimmed = rawKey.trim();
        if (trimmed.length() > IdempotencyKey.MAX_KEY_LENGTH) {
            throw new IllegalArgumentException(
                    "Idempotency-Key must be at most " + IdempotencyKey.MAX_KEY_LENGTH + " characters.");
        }
        return trimmed;
    }

    public record IdempotentResult<T>(int httpStatus, T body, boolean replayed) {
    }
}