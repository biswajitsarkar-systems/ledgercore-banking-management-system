package io.github.biswajitsarkarsystems.ledgercore.security;

import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;

public record AuthenticatedUser(
        Long id,
        String username,
        String email,
        UserRole role) {

    public String authority() {
        return "ROLE_" + role.name();
    }
}