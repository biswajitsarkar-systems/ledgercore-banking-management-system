package io.github.biswajitsarkarsystems.ledgercore.auth.service;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.biswajitsarkarsystems.ledgercore.security.JwtProperties;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseCookie;

class RefreshCookieServiceTest {

    @Test
    void buildsHttpOnlyStrictRefreshCookieWithConfiguredSecurity() {
        JwtProperties properties = new JwtProperties();
        properties.setRefreshExpirationSeconds(604800);
        properties.setCookieSecure(true);

        RefreshCookieService cookieService = new RefreshCookieService(properties);
        ResponseCookie cookie = cookieService.buildRefreshCookie("opaque-token-123");

        assertThat(cookie.getName()).isEqualTo(RefreshCookieService.REFRESH_COOKIE_NAME);
        assertThat(cookie.getValue()).isEqualTo("opaque-token-123");
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.isSecure()).isTrue();
        assertThat(cookie.getSameSite()).isEqualTo("Strict");
        assertThat(cookie.getPath()).isEqualTo("/api/v1/auth");
        assertThat(cookie.getMaxAge()).isEqualTo(Duration.ofSeconds(604800));
    }

    @Test
    void buildsClearCookieWithZeroMaxAge() {
        JwtProperties properties = new JwtProperties();
        properties.setCookieSecure(false);

        RefreshCookieService cookieService = new RefreshCookieService(properties);
        ResponseCookie cookie = cookieService.buildClearCookie();

        assertThat(cookie.getName()).isEqualTo(RefreshCookieService.REFRESH_COOKIE_NAME);
        assertThat(cookie.getValue()).isEmpty();
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.isSecure()).isFalse();
        assertThat(cookie.getSameSite()).isEqualTo("Strict");
        assertThat(cookie.getPath()).isEqualTo("/api/v1/auth");
        assertThat(cookie.getMaxAge()).isEqualTo(Duration.ZERO);
    }

    @Test
    void extractsRefreshCookieWhenPresent() {
        RefreshCookieService cookieService = new RefreshCookieService(new JwtProperties());
        Cookie[] cookies = new Cookie[] {
                new Cookie("other", "abc"),
                new Cookie(RefreshCookieService.REFRESH_COOKIE_NAME, "token-xyz")
        };

        assertThat(cookieService.extractRefreshToken(cookies)).contains("token-xyz");
        assertThat(cookieService.extractRefreshToken(null)).isEmpty();
    }
}