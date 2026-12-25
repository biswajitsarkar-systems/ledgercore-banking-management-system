package io.github.biswajitsarkarsystems.ledgercore.auth.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.biswajitsarkarsystems.ledgercore.config.BootstrapAdminProperties;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import io.github.biswajitsarkarsystems.ledgercore.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class FirstAdminBootstrapSeederTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Test
    void failsFastWhenEmailIsMissing() {
        BootstrapAdminProperties props = properties(true, "   ", "StrongPass@12345");
        FirstAdminBootstrapSeeder seeder = new FirstAdminBootstrapSeeder(props, userRepository, passwordEncoder);

        assertThatThrownBy(() -> seeder.run(new DefaultApplicationArguments()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_BOOTSTRAP_ADMIN_EMAIL");

        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    void failsFastWhenEmailFormatIsInvalid() {
        BootstrapAdminProperties props = properties(true, "not-an-email", "StrongPass@12345");
        FirstAdminBootstrapSeeder seeder = new FirstAdminBootstrapSeeder(props, userRepository, passwordEncoder);

        assertThatThrownBy(() -> seeder.run(new DefaultApplicationArguments()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("valid email");

        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    void failsFastWhenPasswordIsTooShort() {
        BootstrapAdminProperties props = properties(true, "admin@ledgercore.local", "Short@123");
        FirstAdminBootstrapSeeder seeder = new FirstAdminBootstrapSeeder(props, userRepository, passwordEncoder);

        assertThatThrownBy(() -> seeder.run(new DefaultApplicationArguments()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 12 characters");

        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    void failsFastWhenPasswordUsesPlaceholderValue() {
        BootstrapAdminProperties props = properties(true, "admin@ledgercore.local", "ChangeMeAdmin@123");
        FirstAdminBootstrapSeeder seeder = new FirstAdminBootstrapSeeder(props, userRepository, passwordEncoder);

        assertThatThrownBy(() -> seeder.run(new DefaultApplicationArguments()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("default or placeholder");

        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    void seedsFirstAdminWhenNoEnabledAdminExists() {
        BootstrapAdminProperties props = properties(true, "  ADMIN@LedgerCore.local ", "StrongAdminPass#2026!");
        FirstAdminBootstrapSeeder seeder = new FirstAdminBootstrapSeeder(props, userRepository, passwordEncoder);

        when(userRepository.existsByRoleAndEnabledTrue(UserRole.ADMIN)).thenReturn(false);
        when(userRepository.existsByEmailIgnoreCase("admin@ledgercore.local")).thenReturn(false);
        when(userRepository.existsByUsernameIgnoreCase("admin")).thenReturn(false);
        when(passwordEncoder.encode("StrongAdminPass#2026!")).thenReturn("$2a$12$hashedPassword");

        seeder.run(new DefaultApplicationArguments());

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());

        User saved = captor.getValue();
        assertThat(saved.getUsername()).isEqualTo("admin");
        assertThat(saved.getEmail()).isEqualTo("admin@ledgercore.local");
        assertThat(saved.getPasswordHash()).isEqualTo("$2a$12$hashedPassword");
        assertThat(saved.getRole()).isEqualTo(UserRole.ADMIN);
        assertThat(saved.isEnabled()).isTrue();
    }

    @Test
    void skipsSeedingWhenEnabledAdminAlreadyExists() {
        BootstrapAdminProperties props = properties(true, "admin@ledgercore.local", "StrongAdminPass#2026!");
        FirstAdminBootstrapSeeder seeder = new FirstAdminBootstrapSeeder(props, userRepository, passwordEncoder);

        when(userRepository.existsByRoleAndEnabledTrue(UserRole.ADMIN)).thenReturn(true);

        seeder.run(new DefaultApplicationArguments());

        verify(userRepository, never()).save(any());
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void skipsValidationAndSeedingWhenDisabled() {
        BootstrapAdminProperties props = properties(false, "", "");
        FirstAdminBootstrapSeeder seeder = new FirstAdminBootstrapSeeder(props, userRepository, passwordEncoder);

        seeder.run(new DefaultApplicationArguments());

        verifyNoInteractions(userRepository, passwordEncoder);
    }

    private BootstrapAdminProperties properties(boolean enabled, String email, String password) {
        BootstrapAdminProperties props = new BootstrapAdminProperties();
        props.setEnabled(enabled);
        props.setEmail(email);
        props.setPassword(password);
        return props;
    }
}