package io.github.biswajitsarkarsystems.ledgercore.auth.bootstrap;

import io.github.biswajitsarkarsystems.ledgercore.config.BootstrapAdminProperties;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import io.github.biswajitsarkarsystems.ledgercore.user.repository.UserRepository;
import java.util.Locale;
import java.util.List;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class FirstAdminBootstrapSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FirstAdminBootstrapSeeder.class);
    private static final int MIN_PASSWORD_LENGTH = 12;
    private static final String DEFAULT_ADMIN_USERNAME = "admin";
    private static final String DEFAULT_ADMIN_FULL_NAME = "LedgerCore Administrator";
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final List<String> FORBIDDEN_PASSWORD_PATTERNS = List.of(
            "changeme",
            "change_me",
            "replace_with",
            "password123");

    private final BootstrapAdminProperties properties;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public FirstAdminBootstrapSeeder(
            BootstrapAdminProperties properties,
            UserRepository userRepository,
            PasswordEncoder passwordEncoder) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!properties.isEnabled()) {
            log.info("First admin bootstrap seeding is disabled.");
            return;
        }

        String normalizedEmail = validateAndNormalizeEmail(properties.getEmail());
        String rawPassword = validatePassword(properties.getPassword());

        if (userRepository.existsByRoleAndEnabledTrue(UserRole.ADMIN)) {
            log.info("Active ADMIN user already exists; skipping first admin bootstrap seeding.");
            return;
        }

        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new IllegalStateException(
                    "Cannot bootstrap ADMIN: email '" + normalizedEmail + "' is already registered.");
        }

        if (userRepository.existsByUsernameIgnoreCase(DEFAULT_ADMIN_USERNAME)) {
            throw new IllegalStateException(
                    "Cannot bootstrap ADMIN: username '" + DEFAULT_ADMIN_USERNAME + "' is already taken.");
        }

        User admin = new User(
                DEFAULT_ADMIN_USERNAME,
                normalizedEmail,
                passwordEncoder.encode(rawPassword),
                DEFAULT_ADMIN_FULL_NAME,
                UserRole.ADMIN,
                true);

        userRepository.save(admin);
        log.info("Seeded initial ADMIN user with email '{}'.", normalizedEmail);
    }

    private String validateAndNormalizeEmail(String rawEmail) {
        if (rawEmail == null || rawEmail.isBlank()) {
            throw new IllegalStateException(
                    "APP_BOOTSTRAP_ADMIN_EMAIL must be configured and non-blank.");
        }
        String trimmed = rawEmail.trim().toLowerCase(Locale.ROOT);
        if (!EMAIL_PATTERN.matcher(trimmed).matches()) {
            throw new IllegalStateException(
                    "APP_BOOTSTRAP_ADMIN_EMAIL must be a valid email address.");
        }
        return trimmed;
    }

    private String validatePassword(String rawPassword) {
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new IllegalStateException(
                    "APP_BOOTSTRAP_ADMIN_PASSWORD must be configured and non-blank.");
        }
        if (rawPassword.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException(
                    "APP_BOOTSTRAP_ADMIN_PASSWORD must be at least " + MIN_PASSWORD_LENGTH + " characters long.");
        }
        String lower = rawPassword.toLowerCase(Locale.ROOT);
        if (FORBIDDEN_PASSWORD_PATTERNS.stream().anyMatch(lower::contains)) {
            throw new IllegalStateException(
                    "APP_BOOTSTRAP_ADMIN_PASSWORD must not use a default or placeholder value.");
        }
        return rawPassword;
    }
}