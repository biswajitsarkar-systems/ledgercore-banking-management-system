package io.github.biswajitsarkarsystems.ledgercore.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.biswajitsarkarsystems.ledgercore.auth.domain.RefreshToken;
import io.github.biswajitsarkarsystems.ledgercore.auth.dto.AuthDtos.LoginRequest;
import io.github.biswajitsarkarsystems.ledgercore.auth.dto.AuthDtos.RegisterRequest;
import io.github.biswajitsarkarsystems.ledgercore.auth.service.AuthService.AuthSessionResult;
import io.github.biswajitsarkarsystems.ledgercore.auth.service.RefreshTokenService.IssuedRefreshToken;
import io.github.biswajitsarkarsystems.ledgercore.auth.service.RefreshTokenService.RefreshRotationResult;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.ConflictException;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.UnauthorizedException;
import io.github.biswajitsarkarsystems.ledgercore.security.JwtService;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import io.github.biswajitsarkarsystems.ledgercore.user.repository.UserRepository;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtService jwtService;

    @Mock
    private RefreshTokenService refreshTokenService;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(userRepository, passwordEncoder, jwtService, refreshTokenService);
    }

    @Test
    void registerAlwaysCreatesEnabledCustomerAndIssuesTokens() {
        RegisterRequest request = new RegisterRequest(
                "  Biswajit_01 ", "  Biswajit@Example.com ", "StrongPass@123", "  Biswajit Sarkar  ");

        when(userRepository.existsByUsernameIgnoreCase("biswajit_01")).thenReturn(false);
        when(userRepository.existsByEmailIgnoreCase("biswajit@example.com")).thenReturn(false);
        when(passwordEncoder.encode("StrongPass@123")).thenReturn("$2a$12$encoded");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            ReflectionTestUtils.setField(u, "id", 15L);
            return u;
        });
        when(refreshTokenService.issueNewSession(any(User.class)))
                .thenReturn(new IssuedRefreshToken("raw-refresh-1", new RefreshToken(null, "h", "f", Instant.now())));
        when(jwtService.generateAccessToken(any(User.class))).thenReturn("jwt-access-1");
        when(jwtService.getAccessExpirationSeconds()).thenReturn(900L);

        AuthSessionResult result = authService.register(request);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());

        User saved = captor.getValue();
        assertThat(saved.getUsername()).isEqualTo("biswajit_01");
        assertThat(saved.getEmail()).isEqualTo("biswajit@example.com");
        assertThat(saved.getFullName()).isEqualTo("Biswajit Sarkar");
        assertThat(saved.getRole()).isEqualTo(UserRole.CUSTOMER);
        assertThat(saved.isEnabled()).isTrue();

        assertThat(result.response().accessToken()).isEqualTo("jwt-access-1");
        assertThat(result.response().tokenType()).isEqualTo("Bearer");
        assertThat(result.response().expiresIn()).isEqualTo(900L);
        assertThat(result.response().user().role()).isEqualTo(UserRole.CUSTOMER);
        assertThat(result.newRefreshCookieValue()).isEqualTo("raw-refresh-1");
    }

    @Test
    void registerThrowsConflictWhenEmailAlreadyExists() {
        RegisterRequest request = new RegisterRequest(
                "alice", "alice@example.com", "StrongPass@123", "Alice");

        when(userRepository.existsByUsernameIgnoreCase("alice")).thenReturn(false);
        when(userRepository.existsByEmailIgnoreCase("alice@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(request))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Email");

        verifyNoInteractions(passwordEncoder, jwtService, refreshTokenService);
    }

    @Test
    void loginRejectsWrongPasswordOrDisabledUserWithGenericUnauthorized() {
        User disabledUser = new User("sys", "sys@example.com", "$2a$12$hash", "System", UserRole.ADMIN, false);
        when(userRepository.findByEmailIgnoreCase("sys@example.com")).thenReturn(Optional.of(disabledUser));

        assertThatThrownBy(() -> authService.login(new LoginRequest("sys@example.com", "AnyPass@123")))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessage("Invalid email or password.");

        verifyNoInteractions(jwtService, refreshTokenService);
    }

    @Test
    void refreshDuringGraceWindowReturnsAccessTokenWithoutNewRefreshCookie() {
        User user = new User("bob", "bob@example.com", "hash", "Bob", UserRole.CUSTOMER, true);
        ReflectionTestUtils.setField(user, "id", 22L);

        when(refreshTokenService.rotate("grace-token")).thenReturn(RefreshRotationResult.graceWindow(user));
        when(jwtService.generateAccessToken(user)).thenReturn("fresh-jwt");
        when(jwtService.getAccessExpirationSeconds()).thenReturn(900L);

        AuthSessionResult result = authService.refresh("grace-token");

        assertThat(result.response().accessToken()).isEqualTo("fresh-jwt");
        assertThat(result.hasNewRefreshCookie()).isFalse();
    }
}