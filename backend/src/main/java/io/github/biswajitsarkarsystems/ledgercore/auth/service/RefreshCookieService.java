package io.github.biswajitsarkarsystems.ledgercore.auth.service;

import io.github.biswajitsarkarsystems.ledgercore.security.JwtProperties;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.util.Optional;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;

@Service
public class RefreshCookieService {

    public static final String REFRESH_COOKIE_NAME = "ledgercore_refresh";
    public static final String COOKIE_PATH = "/api/v1/auth";
    public static final String SAME_SITE_STRICT = "Strict";

    private final JwtProperties jwtProperties;

    public RefreshCookieService(JwtProperties jwtProperties) {
        this.jwtProperties = jwtProperties;
    }

    public ResponseCookie buildRefreshCookie(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new IllegalArgumentException("Refresh token value must not be blank");
        }
        return ResponseCookie.from(REFRESH_COOKIE_NAME, rawRefreshToken)
                .httpOnly(true)
                .secure(jwtProperties.isCookieSecure())
                .sameSite(SAME_SITE_STRICT)
                .path(COOKIE_PATH)
                .maxAge(Duration.ofSeconds(jwtProperties.getRefreshExpirationSeconds()))
                .build();
    }

    public ResponseCookie buildClearCookie() {
        return ResponseCookie.from(REFRESH_COOKIE_NAME, "")
                .httpOnly(true)
                .secure(jwtProperties.isCookieSecure())
                .sameSite(SAME_SITE_STRICT)
                .path(COOKIE_PATH)
                .maxAge(Duration.ZERO)
                .build();
    }

    public Optional<String> extractRefreshToken(Cookie[] cookies) {
        if (cookies == null) {
            return Optional.empty();
        }
        for (Cookie cookie : cookies) {
            if (REFRESH_COOKIE_NAME.equals(cookie.getName())) {
                String value = cookie.getValue();
                if (value != null && !value.isBlank()) {
                    return Optional.of(value);
                }
            }
        }
        return Optional.empty();
    }
}