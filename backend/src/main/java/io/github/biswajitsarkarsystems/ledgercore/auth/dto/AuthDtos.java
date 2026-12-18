package io.github.biswajitsarkarsystems.ledgercore.auth.dto;

import io.github.biswajitsarkarsystems.ledgercore.user.dto.UserProfileDtos.UserProfileResponse;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AuthDtos {

    private AuthDtos() {
    }

    // Intentionally omits any role field; self-registration always assigns CUSTOMER.
    public record RegisterRequest(
            @NotBlank(message = "Username is required")
            @Size(min = 3, max = 50, message = "Username must be between 3 and 50 characters")
            @Pattern(
                    regexp = "^[a-zA-Z0-9._-]+$",
                    message = "Username may only contain letters, digits, dots, underscores, and hyphens")
            String username,

            @NotBlank(message = "Email is required")
            @Email(message = "Email must be a valid email address")
            @Size(max = 255, message = "Email must be at most 255 characters")
            String email,

            @NotBlank(message = "Password is required")
            @Size(min = 8, max = 100, message = "Password must be between 8 and 100 characters")
            String password,

            @NotBlank(message = "Full name is required")
            @Size(max = 120, message = "Full name must be at most 120 characters")
            String fullName) {
    }

    public record LoginRequest(
            @NotBlank(message = "Email is required")
            @Email(message = "Email must be a valid email address")
            String email,

            @NotBlank(message = "Password is required")
            String password) {
    }

    public record AuthResponse(
            String accessToken,
            String tokenType,
            long expiresIn,
            UserProfileResponse user) {

        public static AuthResponse bearer(String accessToken, long expiresIn, UserProfileResponse user) {
            return new AuthResponse(accessToken, "Bearer", expiresIn, user);
        }
    }
}