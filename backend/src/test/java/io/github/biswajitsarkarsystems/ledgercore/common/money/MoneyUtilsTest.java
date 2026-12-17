package io.github.biswajitsarkarsystems.ledgercore.common.money;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MoneyUtilsTest {

    @Test
    void parseStrictPositiveNormalizesToFourDecimalPlaces() {
        assertThat(MoneyUtils.parseStrictPositive("1250.5")).isEqualByComparingTo("1250.5000");
        assertThat(MoneyUtils.parseStrictPositive("1250.5").scale()).isEqualTo(4);
        assertThat(MoneyUtils.parseStrictPositive("0.0001")).isEqualTo(new BigDecimal("0.0001"));
        assertThat(MoneyUtils.parseStrictPositive("999999999999999.9999"))
                .isEqualTo(new BigDecimal("999999999999999.9999"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "0",
            "0.0000",
            "-10.00",
            "+10.00",
            "10.12345",
            "1000000000000000.00",
            "1,000.00",
            "abc",
            "10."
    })
    void parseStrictPositiveRejectsInvalidStrings(String invalidInput) {
        assertThatThrownBy(() -> MoneyUtils.parseStrictPositive(invalidInput))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void parseStrictPositiveRejectsNull() {
        assertThatThrownBy(() -> MoneyUtils.parseStrictPositive(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void formatReturnsPlainStringWithFourDecimalPlaces() {
        assertThat(MoneyUtils.format(new BigDecimal("1250.5"))).isEqualTo("1250.5000");
        assertThat(MoneyUtils.format(BigDecimal.ZERO)).isEqualTo("0.0000");
        assertThat(MoneyUtils.format(new BigDecimal("-500.25"))).isEqualTo("-500.2500");
    }

    @Test
    void normalizeRejectsMoreThanFourNonZeroDecimalPlaces() {
        assertThatThrownBy(() -> MoneyUtils.normalize(new BigDecimal("1.00005")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}