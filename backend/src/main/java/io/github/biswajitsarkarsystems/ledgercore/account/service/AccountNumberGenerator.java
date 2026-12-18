package io.github.biswajitsarkarsystems.ledgercore.account.service;

import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountType;
import java.security.SecureRandom;
import org.springframework.stereotype.Component;

@Component
public class AccountNumberGenerator {

    private static final int RANDOM_DIGITS = 12;
    private final SecureRandom secureRandom = new SecureRandom();

    public String generate(AccountType type) {
        if (type == null || type == AccountType.SYSTEM_CASH) {
            throw new IllegalArgumentException("Customer account type must be CHECKING or SAVINGS.");
        }

        String prefix = switch (type) {
            case CHECKING -> "LC-CHK-";
            case SAVINGS -> "LC-SAV-";
            case SYSTEM_CASH -> throw new IllegalArgumentException("SYSTEM_CASH accounts cannot be generated.");
        };

        StringBuilder builder = new StringBuilder(prefix.length() + RANDOM_DIGITS);
        builder.append(prefix);
        for (int i = 0; i < RANDOM_DIGITS; i++) {
            builder.append(secureRandom.nextInt(10));
        }
        return builder.toString();
    }
}