package io.github.biswajitsarkarsystems.ledgercore.common.money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.regex.Pattern;

public final class MoneyUtils {

    public static final String CURRENCY_INR = "INR";
    public static final int SCALE = 4;

    private static final Pattern STRICT_DECIMAL_19_4_PATTERN =
            Pattern.compile("^\\d{1,15}(\\.\\d{1,4})?$");

    private MoneyUtils() {
    }

    public static BigDecimal parseStrictPositive(String rawAmount) {
        if (rawAmount == null || !STRICT_DECIMAL_19_4_PATTERN.matcher(rawAmount).matches()) {
            throw new IllegalArgumentException(
                    "Amount must be a positive decimal string with up to 15 integer digits and 4 decimal places");
        }

        BigDecimal parsed = new BigDecimal(rawAmount);
        if (parsed.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Amount must be strictly greater than zero");
        }

        return parsed.setScale(SCALE, RoundingMode.UNNECESSARY);
    }

    public static BigDecimal parseStrictNonNegative(String rawAmount) {
        if (rawAmount == null || !STRICT_DECIMAL_19_4_PATTERN.matcher(rawAmount).matches()) {
            throw new IllegalArgumentException(
                    "Amount must be a non-negative decimal string with up to 15 integer digits and 4 decimal places");
        }
        return new BigDecimal(rawAmount).setScale(SCALE, RoundingMode.UNNECESSARY);
    }

    public static BigDecimal normalize(BigDecimal amount) {
        if (amount == null) {
            throw new IllegalArgumentException("Amount must not be null");
        }
        try {
            return amount.setScale(SCALE, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException("Amount cannot have more than 4 decimal places", ex);
        }
    }

    public static String format(BigDecimal amount) {
        return normalize(amount).toPlainString();
    }
}