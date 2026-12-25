package io.github.biswajitsarkarsystems.ledgercore.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

@Service
public class JwtService {

    private static final int MIN_SECRET_BYTES = 32;
    private static final String CLAIM_USERNAME = "username";
    private static final String CLAIM_EMAIL = "email";
    private static final String CLAIM_ROLE = "role";
    private static final List<String> FORBIDDEN_SECRET_PATTERNS = List.of(
            "replace_with",
            "change_me",
            "changeme",
            "your_secret",
            "default_secret");

    private final JwtProperties properties;
    private final Clock clock;
    private final JwtEncoder jwtEncoder;
    private final JwtDecoder jwtDecoder;

    @Autowired
    public JwtService(JwtProperties properties) {
        this(properties, Clock.systemUTC());
    }

    JwtService(JwtProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;

        SecretKey secretKey = resolveSecretKey(properties.getSecret());
        this.jwtEncoder = new NimbusJwtEncoder(new ImmutableSecret<>(secretKey));

        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(secretKey)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();

        JwtTimestampValidator timestampValidator = new JwtTimestampValidator(Duration.ofSeconds(5));
        timestampValidator.setClock(clock);

        OAuth2TokenValidator<Jwt> validator = new DelegatingOAuth2TokenValidator<>(
                timestampValidator,
                new JwtIssuerValidator(properties.getIssuer()));
        decoder.setJwtValidator(validator);
        this.jwtDecoder = decoder;
    }

    public String generateAccessToken(User user) {
        if (user == null || user.getId() == null) {
            throw new IllegalArgumentException("Persisted user with non-null id is required");
        }
        return generateAccessToken(user.getId(), user.getUsername(), user.getEmail(), user.getRole());
    }

    public String generateAccessToken(Long userId, String username, String email, UserRole role) {
        Instant now = clock.instant();
        Instant expiresAt = now.plusSeconds(properties.getAccessExpirationSeconds());

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(properties.getIssuer())
                .issuedAt(now)
                .expiresAt(expiresAt)
                .id(UUID.randomUUID().toString())
                .subject(String.valueOf(userId))
                .claim(CLAIM_USERNAME, username)
                .claim(CLAIM_EMAIL, email)
                .claim(CLAIM_ROLE, role.name())
                .build();

        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    public AuthenticatedUser parseAccessToken(String token) {
        if (token == null || token.isBlank()) {
            throw new JwtException("Access token must not be blank");
        }

        Jwt jwt = jwtDecoder.decode(token);
        try {
            Long userId = Long.parseLong(jwt.getSubject());
            String username = jwt.getClaimAsString(CLAIM_USERNAME);
            String email = jwt.getClaimAsString(CLAIM_EMAIL);
            String roleClaim = jwt.getClaimAsString(CLAIM_ROLE);

            if (username == null || username.isBlank() || email == null || email.isBlank() || roleClaim == null) {
                throw new JwtException("Access token is missing required user claims");
            }

            UserRole role = UserRole.valueOf(roleClaim);
            return new AuthenticatedUser(userId, username, email, role);
        } catch (IllegalArgumentException ex) {
            throw new JwtException("Access token contains invalid user claims", ex);
        }
    }

    public long getAccessExpirationSeconds() {
        return properties.getAccessExpirationSeconds();
    }

    private SecretKey resolveSecretKey(String rawSecret) {
        if (rawSecret == null || rawSecret.isBlank()) {
            throw new IllegalStateException(
                    "JWT_SECRET must be configured and at least 32 bytes long.");
        }

        String trimmed = rawSecret.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (FORBIDDEN_SECRET_PATTERNS.stream().anyMatch(lower::contains)) {
            throw new IllegalStateException(
                    "JWT_SECRET must not use a default or placeholder value.");
        }
        byte[] keyBytes;
        try {
            byte[] decoded = Base64.getDecoder().decode(trimmed);
            keyBytes = decoded.length >= MIN_SECRET_BYTES
                    ? decoded
                    : trimmed.getBytes(StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            keyBytes = trimmed.getBytes(StandardCharsets.UTF_8);
        }

        if (keyBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "JWT_SECRET must be at least 32 bytes (256 bits) long for HS256 signing.");
        }
        return new SecretKeySpec(keyBytes, "HmacSHA256");
    }
}