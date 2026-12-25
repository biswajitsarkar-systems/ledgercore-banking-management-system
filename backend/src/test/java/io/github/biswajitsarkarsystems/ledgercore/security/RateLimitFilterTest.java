package io.github.biswajitsarkarsystems.ledgercore.security;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

class RateLimitFilterTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void loginRateLimitIgnoresSpoofedForwardedForFromUntrustedRemoteAddr() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(true, 2, 60, 5, 60);

        for (int i = 1; i <= 2; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
            req.setRemoteAddr("203.0.113.10");
            req.addHeader("X-Forwarded-For", "198.51.100." + i);
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, new MockFilterChain());
            assertThat(res.getStatus()).isEqualTo(200);
        }

        MockHttpServletRequest blockedReq = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        blockedReq.setRemoteAddr("203.0.113.10");
        blockedReq.addHeader("X-Forwarded-For", "198.51.100.99");
        MockHttpServletResponse blockedRes = new MockHttpServletResponse();
        filter.doFilter(blockedReq, blockedRes, new MockFilterChain());

        assertThat(blockedRes.getStatus()).isEqualTo(429);
    }

    @Test
    void loginRateLimitUsesRightmostForwardedForFromTrustedProxy() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(true, 2, 60, 5, 60);

        for (int i = 1; i <= 2; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
            req.setRemoteAddr("172.18.0.5");
            req.addHeader("X-Forwarded-For", "198.51.100." + i + ", 203.0.113.50");
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, new MockFilterChain());
            assertThat(res.getStatus()).isEqualTo(200);
        }

        MockHttpServletRequest blockedReq = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        blockedReq.setRemoteAddr("172.18.0.5");
        blockedReq.addHeader("X-Forwarded-For", "198.51.100.99, 203.0.113.50");
        MockHttpServletResponse blockedRes = new MockHttpServletResponse();
        filter.doFilter(blockedReq, blockedRes, new MockFilterChain());

        assertThat(blockedRes.getStatus()).isEqualTo(429);
    }

    @Test
    void loginEndpointReturns429WithRetryAfterWhenCapacityExhausted() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(true, 2, 60, 5, 60);

        for (int i = 0; i < 2; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
            req.setRemoteAddr("10.0.0.15");
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, new MockFilterChain());
            assertThat(res.getStatus()).isEqualTo(200);
        }

        MockHttpServletRequest blockedReq = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        blockedReq.setRemoteAddr("10.0.0.15");
        MockHttpServletResponse blockedRes = new MockHttpServletResponse();

        filter.doFilter(blockedReq, blockedRes, new MockFilterChain());

        assertThat(blockedRes.getStatus()).isEqualTo(429);
        assertThat(blockedRes.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(blockedRes.getHeader(HttpHeaders.RETRY_AFTER)).isNotBlank();
        assertThat(Long.parseLong(blockedRes.getHeader(HttpHeaders.RETRY_AFTER))).isGreaterThanOrEqualTo(1L);
        assertThat(blockedRes.getContentAsString()).contains("rate-limit-exceeded");
    }

    @Test
    void transferEndpointRateLimitsPerAuthenticatedUser() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(true, 10, 60, 1, 60);

        AuthenticatedUser principal = new AuthenticatedUser(42L, "alice", "alice@test.local", UserRole.CUSTOMER);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        principal,
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));

        MockHttpServletRequest firstReq = new MockHttpServletRequest("POST", "/api/v1/transfers");
        MockHttpServletResponse firstRes = new MockHttpServletResponse();
        filter.doFilter(firstReq, firstRes, new MockFilterChain());
        assertThat(firstRes.getStatus()).isEqualTo(200);
        assertThat(firstRes.getHeader(RateLimitFilter.HEADER_REMAINING)).isEqualTo("0");

        MockHttpServletRequest secondReq = new MockHttpServletRequest("POST", "/api/v1/transfers");
        MockHttpServletResponse secondRes = new MockHttpServletResponse();
        filter.doFilter(secondReq, secondRes, new MockFilterChain());
        assertThat(secondRes.getStatus()).isEqualTo(429);
        assertThat(secondRes.getHeader(HttpHeaders.RETRY_AFTER)).isNotBlank();
    }
}