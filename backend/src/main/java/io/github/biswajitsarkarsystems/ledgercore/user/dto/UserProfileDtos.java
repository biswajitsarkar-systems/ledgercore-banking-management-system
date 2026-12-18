package io.github.biswajitsarkarsystems.ledgercore.user.dto;

import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public final class UserProfileDtos {

    private UserProfileDtos() {
    }

    public record UserProfileResponse(
            Long id,
            String username,
            String email,
            String fullName,
            UserRole role,
            Instant createdAt,
            Instant updatedAt) {

        public static UserProfileResponse from(User user) {
            return new UserProfileResponse(
                    user.getId(),
                    user.getUsername(),
                    user.getEmail(),
                    user.getFullName(),
                    user.getRole(),
                    user.getCreatedAt(),
                    user.getUpdatedAt());
        }
    }

    public record UpdateProfileRequest(
            @Size(max = 120, message = "Full name must be at most 120 characters")
            String fullName,

            @Email(message = "Email must be a valid email address")
            @Size(max = 255, message = "Email must be at most 255 characters")
            String email) {
    }
}