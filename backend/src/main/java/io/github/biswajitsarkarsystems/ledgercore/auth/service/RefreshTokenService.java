package io.github.biswajitsarkarsystems.ledgercore.auth.service;

import io.github.biswajitsarkarsystems.ledgercore.auth.domain.RefreshToken;
import io.github.biswajitsarkarsystems.ledgercore.auth.exception.InvalidRefreshTokenException;
import io.github.biswajitsarkarsystems.ledgercore.auth.repository.RefreshTokenRepository;
import io.github.biswajitsarkarsystems.ledgercore.security.JwtProperties;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RefreshTokenService {

    private static final int OPAQUE_TOKEN_BYTES = 32;

    private final RefreshTokenRepository refreshTokenRepository;
    private final JwtProperties jwtProperties;
    private final Clock clock;
    private final SecureRandom secureRandom;

    @Autowired
    public RefreshTokenService(
            RefreshTokenRepository refreshTokenRepository,
            JwtProperties jwtProperties) {
        this(refreshTokenRepository, jwtProperties, Clock.systemUTC(), new SecureRandom());
    }

    RefreshTokenService(
            RefreshTokenRepository refreshTokenRepository,
            JwtProperties jwtProperties,
            Clock clock,
            SecureRandom secureRandom) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.jwtProperties = jwtProperties;
        this.clock = clock;
        this.secureRandom = secureRandom;
    }

    @Transactional
    public IssuedRefreshToken issueNewSession(User user) {
        if (user == null || user.getId() == null) {
            throw new IllegalArgumentException("Persisted user with non-null id is required");
        }
        String familyId = UUID.randomUUID().toString();
        return createAndPersistToken(user, familyId, clock.instant());
    }

    @Transactional(noRollbackFor = InvalidRefreshTokenException.class)
    public RefreshRotationResult rotate(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new InvalidRefreshTokenException("Refresh token is missing", false);
        }

        Instant now = clock.instant();
        String tokenHash = hashToken(rawToken);

        RefreshToken existing = refreshTokenRepository.findLockedByTokenHash(tokenHash)
                .orElseThrow(() -> new InvalidRefreshTokenException("Refresh token is invalid", false));

        User user = existing.getUser();
        if (!user.isEnabled()) {
            revokeFamily(existing.getFamilyId(), now);
            throw new InvalidRefreshTokenException("User account is disabled", false);
        }

        if (existing.isRevoked()) {
            if (isWithinGraceWindow(existing, now)) {
                return RefreshRotationResult.graceWindow(user);
            }
            revokeFamily(existing.getFamilyId(), now);
            throw new InvalidRefreshTokenException(
                    "Refresh token reuse detected; session family revoked", true);
        }

        if (existing.isExpired(now)) {
            existing.setRevokedAt(now);
            refreshTokenRepository.save(existing);
            throw new InvalidRefreshTokenException("Refresh token has expired", false);
        }

        IssuedRefreshToken replacement = createAndPersistToken(user, existing.getFamilyId(), now);
        existing.setRevokedAt(now);
        existing.setReplacedById(replacement.entity().getId());
        refreshTokenRepository.save(existing);

        return RefreshRotationResult.rotated(user, replacement.rawToken());
    }

    @Transactional
    public void revokeByRawToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        String tokenHash = hashToken(rawToken);
        refreshTokenRepository.findByTokenHash(tokenHash)
                .ifPresent(token -> revokeFamily(token.getFamilyId(), clock.instant()));
    }

    @Transactional
    public void revokeAllForUser(Long userId) {
        if (userId == null) {
            return;
        }
        Instant now = clock.instant();
        List<RefreshToken> activeTokens = refreshTokenRepository.findAllByUserIdAndRevokedAtIsNull(userId);
        if (activeTokens.isEmpty()) {
            return;
        }
        for (RefreshToken token : activeTokens) {
            token.setRevokedAt(now);
        }
        refreshTokenRepository.saveAll(activeTokens);
    }

    public String hashToken(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashBytes);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm is not available", ex);
        }
    }

    private IssuedRefreshToken createAndPersistToken(User user, String familyId, Instant now) {
        String rawToken = generateOpaqueToken();
        String tokenHash = hashToken(rawToken);
        Instant expiresAt = now.plusSeconds(jwtProperties.getRefreshExpirationSeconds());

        RefreshToken entity = new RefreshToken(user, tokenHash, familyId, expiresAt);
        RefreshToken saved = refreshTokenRepository.save(entity);
        return new IssuedRefreshToken(rawToken, saved);
    }

    private boolean isWithinGraceWindow(RefreshToken revokedToken, Instant now) {
        Long replacementId = revokedToken.getReplacedById();
        if (replacementId == null) {
            return false;
        }

        long graceSeconds = Math.max(0L, jwtProperties.getRefreshGraceSeconds());
        Instant graceDeadline = revokedToken.getRevokedAt().plusSeconds(graceSeconds);
        if (now.isAfter(graceDeadline)) {
            return false;
        }

        return refreshTokenRepository.findById(replacementId)
                .filter(replacement -> !replacement.isRevoked() && !replacement.isExpired(now))
                .isPresent();
    }

    private void revokeFamily(String familyId, Instant now) {
        List<RefreshToken> activeTokens = refreshTokenRepository.findAllByFamilyIdAndRevokedAtIsNull(familyId);
        if (activeTokens.isEmpty()) {
            return;
        }
        for (RefreshToken token : activeTokens) {
            token.setRevokedAt(now);
        }
        refreshTokenRepository.saveAll(activeTokens);
    }

    private String generateOpaqueToken() {
        byte[] bytes = new byte[OPAQUE_TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public record IssuedRefreshToken(String rawToken, RefreshToken entity) {
    }

    public record RefreshRotationResult(User user, String newRawRefreshToken, boolean graceWindowHit) {

        public static RefreshRotationResult rotated(User user, String newRawRefreshToken) {
            return new RefreshRotationResult(user, newRawRefreshToken, false);
        }

        public static RefreshRotationResult graceWindow(User user) {
            return new RefreshRotationResult(user, null, true);
        }

        public boolean hasNewRefreshToken() {
            return newRawRefreshToken != null && !newRawRefreshToken.isBlank();
        }
    }
}