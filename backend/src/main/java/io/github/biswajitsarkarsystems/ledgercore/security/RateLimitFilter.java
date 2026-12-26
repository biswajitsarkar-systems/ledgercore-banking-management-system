package io.github.biswajitsarkarsystems.ledgercore.security;

import io.github.biswajitsarkarsystems.ledgercore.common.web.CorrelationIdFilter;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.net.InetAddress;
import java.net.UnknownHostException;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UriUtils;

public class RateLimitFilter extends OncePerRequestFilter {

    public static final String HEADER_REMAINING = "X-Rate-Limit-Remaining";
    private static final String LOGIN_PATH = "/api/v1/auth/login";
    private static final String TRANSFER_PATH = "/api/v1/transfers";

    private final boolean enabled;
    private final long loginCapacity;
    private final long loginRefillSeconds;
    private final long transferCapacity;
    private final long transferRefillSeconds;

    private final ConcurrentMap<String, Bucket> buckets = new ConcurrentHashMap<>();

    public RateLimitFilter(
            boolean enabled,
            long loginCapacity,
            long loginRefillSeconds,
            long transferCapacity,
            long transferRefillSeconds) {
        this.enabled = enabled;
        this.loginCapacity = Math.max(1L, loginCapacity);
        this.loginRefillSeconds = Math.max(1L, loginRefillSeconds);
        this.transferCapacity = Math.max(1L, transferCapacity);
        this.transferRefillSeconds = Math.max(1L, transferRefillSeconds);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if (!enabled || !HttpMethod.POST.matches(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        String path = resolveRequestPath(request);
        Bucket bucket = resolveBucket(request, path);
        if (bucket == null) {
            filterChain.doFilter(request, response);
            return;
        }

        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1L);
        if (probe.isConsumed()) {
            response.setHeader(HEADER_REMAINING, String.valueOf(probe.getRemainingTokens()));
            filterChain.doFilter(request, response);
            return;
        }

        long retryAfterSeconds = Math.max(1L, (long) Math.ceil(probe.getNanosToWaitForRefill() / 1_000_000_000.0));
        writeTooManyRequests(request, response, retryAfterSeconds);
    }

    private String resolveRequestPath(HttpServletRequest request) {
        String servletPath = request.getServletPath();
        String pathInfo = request.getPathInfo();
        if (servletPath != null && !servletPath.isEmpty()) {
            return pathInfo != null ? servletPath + pathInfo : servletPath;
        }
        String uri = request.getRequestURI();
        if (uri == null) {
            return "";
        }
        try {
            return UriUtils.decode(uri, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            return uri;
        }
    }

    private Bucket resolveBucket(HttpServletRequest request, String path) {
        if (LOGIN_PATH.equals(path)) {
            String key = "login:ip:" + resolveClientIp(request);
            return buckets.computeIfAbsent(key, ignored -> createBucket(loginCapacity, loginRefillSeconds));
        }

        if (TRANSFER_PATH.equals(path)) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser user)) {
                return null; // Let Spring Security handle 401 Unauthorized
            }
            String key = "transfer:user:" + user.id();
            return buckets.computeIfAbsent(key, ignored -> createBucket(transferCapacity, transferRefillSeconds));
        }

        return null;
    }

    private Bucket createBucket(long capacity, long refillSeconds) {
        return Bucket.builder()
                .addLimit(limit -> limit.capacity(capacity).refillGreedy(capacity, Duration.ofSeconds(refillSeconds)))
                .build();
    }

    private String resolveClientIp(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        if (isTrustedProxy(remoteAddr)) {
            String forwardedFor = request.getHeader("X-Forwarded-For");
            if (forwardedFor != null && !forwardedFor.isBlank()) {
                String[] parts = forwardedFor.split(",");
                for (int i = parts.length - 1; i >= 0; i--) {
                    String candidate = parts[i].trim();
                    if (!candidate.isEmpty()) {
                        return candidate;
                    }
                }
            }
        }
        return remoteAddr != null && !remoteAddr.isBlank() ? remoteAddr : "unknown";
    }

    private boolean isTrustedProxy(String remoteAddr) {
        if (remoteAddr == null || remoteAddr.isBlank()) {
            return false;
        }
        try {
            InetAddress address = InetAddress.getByName(remoteAddr.trim());
            return address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress();
        } catch (UnknownHostException ex) {
            return false;
        }
    }

    private void writeTooManyRequests(
            HttpServletRequest request,
            HttpServletResponse response,
            long retryAfterSeconds) throws IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
        response.setHeader(HEADER_REMAINING, "0");

        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
        String correlationField = (correlationId != null && !correlationId.isBlank())
                ? ",\"correlationId\":\"" + escapeJson(correlationId) + "\""
                : "";

        String body = """
                {"type":"https://ledgercore.local/errors/rate-limit-exceeded","title":"Too Many Requests","status":429,"detail":"Rate limit exceeded. Please retry after %d second(s).","instance":"%s","timestamp":"%s","retryAfterSeconds":%d%s}"""
                .formatted(
                        retryAfterSeconds,
                        escapeJson(request.getRequestURI()),
                        Instant.now().toString(),
                        retryAfterSeconds,
                        correlationField);

        response.getWriter().write(body);
    }

    private String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}