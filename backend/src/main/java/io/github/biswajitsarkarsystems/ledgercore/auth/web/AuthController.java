package io.github.biswajitsarkarsystems.ledgercore.auth.web;

import io.github.biswajitsarkarsystems.ledgercore.auth.dto.AuthDtos.AuthResponse;
import io.github.biswajitsarkarsystems.ledgercore.auth.dto.AuthDtos.LoginRequest;
import io.github.biswajitsarkarsystems.ledgercore.auth.dto.AuthDtos.RegisterRequest;
import io.github.biswajitsarkarsystems.ledgercore.auth.exception.InvalidRefreshTokenException;
import io.github.biswajitsarkarsystems.ledgercore.auth.service.AuthService;
import io.github.biswajitsarkarsystems.ledgercore.auth.service.AuthService.AuthSessionResult;
import io.github.biswajitsarkarsystems.ledgercore.auth.service.RefreshCookieService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final RefreshCookieService refreshCookieService;

    public AuthController(AuthService authService, RefreshCookieService refreshCookieService) {
        this.authService = authService;
        this.refreshCookieService = refreshCookieService;
    }

    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        AuthSessionResult result = authService.register(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(
                        HttpHeaders.SET_COOKIE,
                        refreshCookieService.buildRefreshCookie(result.newRefreshCookieValue()).toString())
                .body(result.response());
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        AuthSessionResult result = authService.login(request);
        return ResponseEntity.ok()
                .header(
                        HttpHeaders.SET_COOKIE,
                        refreshCookieService.buildRefreshCookie(result.newRefreshCookieValue()).toString())
                .body(result.response());
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(HttpServletRequest request) {
        String rawToken = refreshCookieService.extractRefreshToken(request.getCookies())
                .orElseThrow(() -> new InvalidRefreshTokenException("Refresh token cookie is missing.", false));

        AuthSessionResult result = authService.refresh(rawToken);
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok();
        if (result.hasNewRefreshCookie()) {
            builder.header(
                    HttpHeaders.SET_COOKIE,
                    refreshCookieService.buildRefreshCookie(result.newRefreshCookieValue()).toString());
        }
        return builder.body(result.response());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        refreshCookieService.extractRefreshToken(request.getCookies())
                .ifPresent(authService::logout);

        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, refreshCookieService.buildClearCookie().toString())
                .build();
    }
}