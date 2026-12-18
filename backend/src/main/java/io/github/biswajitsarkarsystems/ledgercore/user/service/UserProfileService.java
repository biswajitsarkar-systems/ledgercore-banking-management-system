package io.github.biswajitsarkarsystems.ledgercore.user.service;

import io.github.biswajitsarkarsystems.ledgercore.common.exception.ConflictException;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.UnauthorizedException;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import io.github.biswajitsarkarsystems.ledgercore.user.dto.UserProfileDtos.UpdateProfileRequest;
import io.github.biswajitsarkarsystems.ledgercore.user.dto.UserProfileDtos.UserProfileResponse;
import io.github.biswajitsarkarsystems.ledgercore.user.repository.UserRepository;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserProfileService {

    private final UserRepository userRepository;

    public UserProfileService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public UserProfileResponse getProfile(Long userId) {
        User user = findActiveUser(userId);
        return UserProfileResponse.from(user);
    }

    @Transactional
    public UserProfileResponse updateProfile(Long userId, UpdateProfileRequest request) {
        if (request == null || (request.fullName() == null && request.email() == null)) {
            throw new IllegalArgumentException("At least one field (fullName or email) must be provided.");
        }

        User user = findActiveUser(userId);

        if (request.fullName() != null) {
            String trimmedName = request.fullName().trim();
            if (trimmedName.isEmpty()) {
                throw new IllegalArgumentException("Full name must not be blank.");
            }
            user.setFullName(trimmedName);
        }

        if (request.email() != null) {
            String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
            if (normalizedEmail.isEmpty()) {
                throw new IllegalArgumentException("Email must not be blank.");
            }
            if (!normalizedEmail.equalsIgnoreCase(user.getEmail())
                    && userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
                throw new ConflictException("Email is already registered.");
            }
            user.setEmail(normalizedEmail);
        }

        User saved = userRepository.save(user);
        return UserProfileResponse.from(saved);
    }

    private User findActiveUser(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Authenticated user account was not found."));
        if (!user.isEnabled()) {
            throw new UnauthorizedException("User account is disabled.");
        }
        return user;
    }
}