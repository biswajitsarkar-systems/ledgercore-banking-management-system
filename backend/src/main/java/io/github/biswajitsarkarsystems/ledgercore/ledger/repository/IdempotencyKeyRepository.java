package io.github.biswajitsarkarsystems.ledgercore.ledger.repository;

import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.IdempotencyKey;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKey, Long> {

    Optional<IdempotencyKey> findByUserIdAndIdempotencyKey(Long userId, String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT k FROM IdempotencyKey k WHERE k.user.id = :userId AND k.idempotencyKey = :key")
    Optional<IdempotencyKey> findLockedByUserIdAndIdempotencyKey(
            @Param("userId") Long userId,
            @Param("key") String key);
}