package io.github.biswajitsarkarsystems.ledgercore.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.biswajitsarkarsystems.ledgercore.auth.domain.RefreshToken;
import io.github.biswajitsarkarsystems.ledgercore.auth.exception.InvalidRefreshTokenException;
import io.github.biswajitsarkarsystems.ledgercore.auth.repository.RefreshTokenRepository;
import io.github.biswajitsarkarsystems.ledgercore.auth.service.RefreshTokenService.IssuedRefreshToken;
import io.github.biswajitsarkarsystems.ledgercore.auth.service.RefreshTokenService.RefreshRotationResult;
import io.github.biswajitsarkarsystems.ledgercore.security.JwtProperties;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class RefreshTokenServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-19T00:00:00Z");

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    private RefreshTokenService refreshTokenService;
    private User activeUser;

    @BeforeEach
    void setUp() {
        JwtProperties properties = new JwtProperties();
        properties.setRefreshExpirationSeconds(604800);
        properties.setRefreshGraceSeconds(10);

        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        refreshTokenService = new RefreshTokenService(
                refreshTokenRepository,
                properties,
                fixedClock,
                new SecureRandom());

        activeUser = new User("biswajit", "biswajit@example.com", "hash", "Biswajit Sarkar", UserRole.CUSTOMER, true);
        ReflectionTestUtils.setField(activeUser, "id", 10L);
    }

    @Test
    void issueNewSessionStoresSha256HashAndReturnsOpaqueToken() {
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(inv -> {
            RefreshToken saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 100L);
            return saved;
        });

        IssuedRefreshToken issued = refreshTokenService.issueNewSession(activeUser);

        assertThat(issued.rawToken()).isNotBlank();
        assertThat(issued.entity().getTokenHash()).hasSize(64);
        assertThat(issued.entity().getTokenHash()).isEqualTo(refreshTokenService.hashToken(issued.rawToken()));
        assertThat(issued.entity().getTokenHash()).isNotEqualTo(issued.rawToken());
        assertThat(issued.entity().getFamilyId()).hasSize(36);
        assertThat(issued.entity().getExpiresAt()).isEqualTo(FIXED_NOW.plusSeconds(604800));
    }

    @Test
    void rotateIssuesReplacementTokenInSameFamilyAndMarksOldReplaced() {
        String rawOldToken = "raw-old-token-value";
        String oldHash = refreshTokenService.hashToken(rawOldToken);
        RefreshToken existing = new RefreshToken(
                activeUser, oldHash, "11111111-1111-1111-1111-111111111111", FIXED_NOW.plusSeconds(3600));
        ReflectionTestUtils.setField(existing, "id", 100L);

        when(refreshTokenRepository.findLockedByTokenHash(oldHash)).thenReturn(Optional.of(existing));
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(inv -> {
            RefreshToken token = inv.getArgument(0);
            if (token.getId() == null) {
                ReflectionTestUtils.setField(token, "id", 200L);
            }
            return token;
        });

        RefreshRotationResult result = refreshTokenService.rotate(rawOldToken);

        assertThat(result.user()).isSameAs(activeUser);
        assertThat(result.graceWindowHit()).isFalse();
        assertThat(result.hasNewRefreshToken()).isTrue();
        assertThat(result.newRawRefreshToken()).isNotEqualTo(rawOldToken);
        assertThat(existing.getRevokedAt()).isEqualTo(FIXED_NOW);
        assertThat(existing.getReplacedById()).isEqualTo(200L);
    }

    @Test
    void rotateWithinGraceWindowSucceedsWithoutRevokingFamilyOrIssuingNewCookie() {
        String rawOldToken = "raw-old-token-grace";
        String oldHash = refreshTokenService.hashToken(rawOldToken);
        RefreshToken existing = new RefreshToken(
                activeUser, oldHash, "22222222-2222-2222-2222-222222222222", FIXED_NOW.plusSeconds(3600));
        ReflectionTestUtils.setField(existing, "id", 100L);
        existing.setRevokedAt(FIXED_NOW.minusSeconds(5));
        existing.setReplacedById(200L);

        RefreshToken replacement = new RefreshToken(
                activeUser, "b".repeat(64), "22222222-2222-2222-2222-222222222222", FIXED_NOW.plusSeconds(604800));
        ReflectionTestUtils.setField(replacement, "id", 200L);

        when(refreshTokenRepository.findLockedByTokenHash(oldHash)).thenReturn(Optional.of(existing));
        when(refreshTokenRepository.findById(200L)).thenReturn(Optional.of(replacement));

        RefreshRotationResult result = refreshTokenService.rotate(rawOldToken);

        assertThat(result.user()).isSameAs(activeUser);
        assertThat(result.graceWindowHit()).isTrue();
        assertThat(result.hasNewRefreshToken()).isFalse();
        verify(refreshTokenRepository, never()).findAllByFamilyIdAndRevokedAtIsNull(any());
    }

    @Test
    void rotateAfterGraceWindowDetectsReuseAndRevokesEntireFamily() {
        String rawOldToken = "raw-stolen-token";
        String oldHash = refreshTokenService.hashToken(rawOldToken);
        String familyId = "33333333-3333-3333-3333-333333333333";

        RefreshToken existing = new RefreshToken(
                activeUser, oldHash, familyId, FIXED_NOW.plusSeconds(3600));
        ReflectionTestUtils.setField(existing, "id", 100L);
        existing.setRevokedAt(FIXED_NOW.minusSeconds(15));
        existing.setReplacedById(200L);

        RefreshToken activeChild = new RefreshToken(
                activeUser, "c".repeat(64), familyId, FIXED_NOW.plusSeconds(604800));
        ReflectionTestUtils.setField(activeChild, "id", 200L);

        when(refreshTokenRepository.findLockedByTokenHash(oldHash)).thenReturn(Optional.of(existing));
        when(refreshTokenRepository.findAllByFamilyIdAndRevokedAtIsNull(familyId))
                .thenReturn(List.of(activeChild));

        assertThatThrownBy(() -> refreshTokenService.rotate(rawOldToken))
                .isInstanceOf(InvalidRefreshTokenException.class)
                .satisfies(ex -> assertThat(((InvalidRefreshTokenException) ex).isReuseDetected()).isTrue());

        assertThat(activeChild.getRevokedAt()).isEqualTo(FIXED_NOW);
        verify(refreshTokenRepository).saveAll(List.of(activeChild));
    }

    @Test
    void rotateRevokedTokenWithoutReplacementDetectsReuseAndRevokesFamily() {
        String rawToken = "logged-out-token";
        String tokenHash = refreshTokenService.hashToken(rawToken);
        String familyId = "44444444-4444-4444-4444-444444444444";

        RefreshToken existing = new RefreshToken(
                activeUser, tokenHash, familyId, FIXED_NOW.plusSeconds(3600));
        existing.setRevokedAt(FIXED_NOW.minusSeconds(2));

        RefreshToken sibling = new RefreshToken(
                activeUser, "d".repeat(64), familyId, FIXED_NOW.plusSeconds(3600));

        when(refreshTokenRepository.findLockedByTokenHash(tokenHash)).thenReturn(Optional.of(existing));
        when(refreshTokenRepository.findAllByFamilyIdAndRevokedAtIsNull(familyId))
                .thenReturn(List.of(sibling));

        assertThatThrownBy(() -> refreshTokenService.rotate(rawToken))
                .isInstanceOf(InvalidRefreshTokenException.class)
                .satisfies(ex -> assertThat(((InvalidRefreshTokenException) ex).isReuseDetected()).isTrue());

        assertThat(sibling.getRevokedAt()).isEqualTo(FIXED_NOW);
    }

    @Test
    void rotateExpiredTokenMarksRevokedAndRejectsWithoutReuseFlag() {
        String rawToken = "expired-token";
        String tokenHash = refreshTokenService.hashToken(rawToken);
        RefreshToken expired = new RefreshToken(
                activeUser, tokenHash, "55555555-5555-5555-5555-555555555555", FIXED_NOW.minusSeconds(1));

        when(refreshTokenRepository.findLockedByTokenHash(tokenHash)).thenReturn(Optional.of(expired));

        assertThatThrownBy(() -> refreshTokenService.rotate(rawToken))
                .isInstanceOf(InvalidRefreshTokenException.class)
                .satisfies(ex -> assertThat(((InvalidRefreshTokenException) ex).isReuseDetected()).isFalse());

        assertThat(expired.getRevokedAt()).isEqualTo(FIXED_NOW);
        verify(refreshTokenRepository).save(expired);
    }

    @Test
    void revokeByRawTokenRevokesActiveFamilyTokens() {
        String rawToken = "logout-token";
        String tokenHash = refreshTokenService.hashToken(rawToken);
        String familyId = "66666666-6666-6666-6666-666666666666";

        RefreshToken token = new RefreshToken(
                activeUser, tokenHash, familyId, FIXED_NOW.plusSeconds(3600));

        when(refreshTokenRepository.findByTokenHash(tokenHash)).thenReturn(Optional.of(token));
        when(refreshTokenRepository.findAllByFamilyIdAndRevokedAtIsNull(familyId))
                .thenReturn(List.of(token));

        refreshTokenService.revokeByRawToken(rawToken);

        assertThat(token.getRevokedAt()).isEqualTo(FIXED_NOW);
        verify(refreshTokenRepository).saveAll(List.of(token));
    }
}