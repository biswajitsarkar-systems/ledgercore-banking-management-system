package io.github.biswajitsarkarsystems.ledgercore.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtException;

class JwtServiceTest {

    private static final String BASE64_SECRET_A = Base64.getEncoder()
            .encodeToString("ledgercore-super-secret-signing-key-256-bits-A!".getBytes(StandardCharsets.UTF_8));
    private static final String BASE64_SECRET_B = Base64.getEncoder()
            .encodeToString("ledgercore-different-signing-key-256-bits-BBB!".getBytes(StandardCharsets.UTF_8));

    @Test
    void generatesAndParsesValidAccessToken() {
        JwtService jwtService = new JwtService(properties(BASE64_SECRET_A, 900, "ledgercore"));

        String token = jwtService.generateAccessToken(42L, "biswajit", "biswajit@example.com", UserRole.CUSTOMER);
        AuthenticatedUser principal = jwtService.parseAccessToken(token);

        assertThat(principal.id()).isEqualTo(42L);
        assertThat(principal.username()).isEqualTo("biswajit");
        assertThat(principal.email()).isEqualTo("biswajit@example.com");
        assertThat(principal.role()).isEqualTo(UserRole.CUSTOMER);
        assertThat(principal.authority()).isEqualTo("ROLE_CUSTOMER");
    }

    @Test
    void rejectsTokenSignedWithDifferentSecret() {
        JwtService issuerService = new JwtService(properties(BASE64_SECRET_A, 900, "ledgercore"));
        JwtService verifierService = new JwtService(properties(BASE64_SECRET_B, 900, "ledgercore"));

        String token = issuerService.generateAccessToken(1L, "admin", "admin@ledgercore.local", UserRole.ADMIN);

        assertThatThrownBy(() -> verifierService.parseAccessToken(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsExpiredToken() {
        Clock pastClock = Clock.fixed(Instant.now().minusSeconds(1200), ZoneOffset.UTC);
        JwtService expiredIssuer = new JwtService(properties(BASE64_SECRET_A, 60, "ledgercore"), pastClock);
        JwtService verifier = new JwtService(properties(BASE64_SECRET_A, 900, "ledgercore"));

        String expiredToken = expiredIssuer.generateAccessToken(7L, "alice", "alice@example.com", UserRole.CUSTOMER);

        assertThatThrownBy(() -> verifier.parseAccessToken(expiredToken))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsTokenWithMismatchedIssuer() {
        JwtService otherIssuer = new JwtService(properties(BASE64_SECRET_A, 900, "other-issuer"));
        JwtService verifier = new JwtService(properties(BASE64_SECRET_A, 900, "ledgercore"));

        String token = otherIssuer.generateAccessToken(7L, "alice", "alice@example.com", UserRole.CUSTOMER);

        assertThatThrownBy(() -> verifier.parseAccessToken(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void failsFastWhenSecretIsTooShortOrBlank() {
        assertThatThrownBy(() -> new JwtService(properties("short-secret", 900, "ledgercore")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 32 bytes");

        assertThatThrownBy(() -> new JwtService(properties("   ", 900, "ledgercore")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET");
    }

    @Test
    void failsFastWhenSecretUsesPlaceholderValue() {
        assertThatThrownBy(() -> new JwtService(properties(
                "replace_with_a_strong_base64_encoded_secret_at_least_32_bytes_long", 900, "ledgercore")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("default or placeholder");
    }

    private JwtProperties properties(String secret, long accessExpSeconds, String issuer) {
        JwtProperties props = new JwtProperties();
        props.setSecret(secret);
        props.setAccessExpirationSeconds(accessExpSeconds);
        props.setIssuer(issuer);
        return props;
    }
}