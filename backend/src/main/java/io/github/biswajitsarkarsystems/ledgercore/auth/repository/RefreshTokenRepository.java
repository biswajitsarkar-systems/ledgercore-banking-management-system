package io.github.biswajitsarkarsystems.ledgercore.auth.repository;

import io.github.biswajitsarkarsystems.ledgercore.auth.domain.RefreshToken;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    List<RefreshToken> findAllByFamilyIdAndRevokedAtIsNull(String familyId);

    List<RefreshToken> findAllByUserIdAndRevokedAtIsNull(Long userId);
}