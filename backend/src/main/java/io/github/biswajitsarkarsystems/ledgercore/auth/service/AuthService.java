package io.github.biswajitsarkarsystems.ledgercore.auth.service;

import io.github.biswajitsarkarsystems.ledgercore.auth.dto.AuthDtos.AuthResponse;
import io.github.biswajitsarkarsystems.ledgercore.auth.dto.AuthDtos.LoginRequest;
import io.github.biswajitsarkarsystems.ledgercore.auth.dto.AuthDtos.RegisterRequest;
import io.github.biswajitsarkarsystems.ledgercore.auth.service.RefreshTokenService.IssuedRefreshToken;
import io.github.biswajitsarkarsystems.ledgercore.auth.service.RefreshTokenService.RefreshRotationResult;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.ConflictException;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.UnauthorizedException;
import io.github.biswajitsarkarsystems.ledgercore.security.JwtService;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import io.github.biswajitsarkarsystems.ledgercore.user.dto.UserProfileDtos.UserProfileResponse;
import io.github.biswajitsarkarsystems.ledgercore.user.repository.UserRepository;
import java.util.Locale;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            RefreshTokenService refreshTokenService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
    }

    @Transactional
    public AuthSessionResult register(RegisterRequest request) {
        String normalizedUsername = request.username().trim().toLowerCase(Locale.ROOT);
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        String trimmedFullName = request.fullName().trim();

        if (userRepository.existsByUsernameIgnoreCase(normalizedUsername)) {
            throw new ConflictException("Username is already taken.");
        }
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ConflictException("Email is already registered.");
        }

        User user = new User(
                normalizedUsername,
                normalizedEmail,
                passwordEncoder.encode(request.password()),
                trimmedFullName,
                UserRole.CUSTOMER,
                true);

        User saved = userRepository.save(user);
        IssuedRefreshToken refresh = refreshTokenService.issueNewSession(saved);
        String accessToken = jwtService.generateAccessToken(saved);

        AuthResponse response = AuthResponse.bearer(
                accessToken,
                jwtService.getAccessExpirationSeconds(),
                UserProfileResponse.from(saved));

        return new AuthSessionResult(response, refresh.rawToken());
    }

    @Transactional
    public AuthSessionResult login(LoginRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);

        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .filter(User::isEnabled)
                .filter(u -> passwordEncoder.matches(request.password(), u.getPasswordHash()))
                .orElseThrow(() -> new UnauthorizedException("Invalid email or password."));

        IssuedRefreshToken refresh = refreshTokenService.issueNewSession(user);
        String accessToken = jwtService.generateAccessToken(user);

        AuthResponse response = AuthResponse.bearer(
                accessToken,
                jwtService.getAccessExpirationSeconds(),
                UserProfileResponse.from(user));

        return new AuthSessionResult(response, refresh.rawToken());
    }

    // Intentionally non-transactional so RefreshTokenService.rotate owns the
    // noRollbackFor(InvalidRefreshTokenException) commit boundary on reuse detection.
    public AuthSessionResult refresh(String rawRefreshToken) {
        RefreshRotationResult rotation = refreshTokenService.rotate(rawRefreshToken);
        User user = rotation.user();
        String accessToken = jwtService.generateAccessToken(user);

        AuthResponse response = AuthResponse.bearer(
                accessToken,
                jwtService.getAccessExpirationSeconds(),
                UserProfileResponse.from(user));

        return new AuthSessionResult(response, rotation.newRawRefreshToken());
    }

    public void logout(String rawRefreshToken) {
        refreshTokenService.revokeByRawToken(rawRefreshToken);
    }

    public record AuthSessionResult(AuthResponse response, String newRefreshCookieValue) {

        public boolean hasNewRefreshCookie() {
            return newRefreshCookieValue != null && !newRefreshCookieValue.isBlank();
        }
    }
}