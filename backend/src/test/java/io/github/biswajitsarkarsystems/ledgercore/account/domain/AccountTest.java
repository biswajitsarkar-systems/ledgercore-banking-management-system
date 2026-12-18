package io.github.biswajitsarkarsystems.ledgercore.account.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.biswajitsarkarsystems.ledgercore.account.service.AccountNumberGenerator;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AccountTest {

    private User customer;

    @BeforeEach
    void setUp() {
        customer = new User("biswajit", "biswajit@example.com", "hash", "Biswajit Sarkar", UserRole.CUSTOMER, true);
    }

    @Test
    void newAccountDefaultsToActiveInrZeroBalanceAndFourScaleDailyLimit() {
        Account account = new Account("LC-SAV-100000000001", customer, AccountType.SAVINGS, null);

        assertThat(account.getCurrency()).isEqualTo("INR");
        assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(account.getBalance()).isEqualByComparingTo("0.0000");
        assertThat(account.getBalance().scale()).isEqualTo(4);
        assertThat(account.getDailyLimit()).isEqualByComparingTo("50000.0000");
        assertThat(account.getDailyLimit().scale()).isEqualTo(4);
    }

    @Test
    void freezeUnfreezeAndCloseLifecycleTransitionsWorkCorrectly() {
        Account account = new Account("LC-CHK-100000000002", customer, AccountType.CHECKING, new BigDecimal("25000"));

        account.freeze();
        assertThat(account.getStatus()).isEqualTo(AccountStatus.FROZEN);

        account.unfreeze();
        assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);

        account.close();
        assertThat(account.getStatus()).isEqualTo(AccountStatus.CLOSED);

        assertThatThrownBy(account::freeze)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Closed account");

        assertThatThrownBy(account::unfreeze)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("frozen");
    }

    @Test
    void cannotCloseAccountWithNonZeroBalance() {
        Account account = new Account("LC-SAV-100000000003", customer, AccountType.SAVINGS, new BigDecimal("10000"));
        account.credit(new BigDecimal("250.50"));

        assertThatThrownBy(account::close)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("0.0000 INR");
    }

    @Test
    void customerDebitBlocksNegativeBalanceWhileSystemCashAllowsNegativeBalance() {
        Account customerAccount = new Account("LC-SAV-100000000004", customer, AccountType.SAVINGS, null);
        customerAccount.credit(new BigDecimal("100.00"));

        assertThatThrownBy(() -> customerAccount.debit(new BigDecimal("100.0001")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Insufficient");

        Account systemCash = new Account("SYS-INR-CASH-0001", customer, AccountType.SYSTEM_CASH, BigDecimal.ZERO);
        systemCash.debit(new BigDecimal("500.25"));
        assertThat(systemCash.getBalance()).isEqualByComparingTo("-500.2500");
    }

    @Test
    void systemCashAccountCannotBeFrozenClosedOrHaveDailyLimitChanged() {
        Account systemCash = new Account("SYS-INR-CASH-0001", customer, AccountType.SYSTEM_CASH, BigDecimal.ZERO);

        assertThatThrownBy(systemCash::freeze).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(systemCash::close).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> systemCash.updateDailyLimit(new BigDecimal("1000")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsDailyLimitWithNegativeValueOrMoreThanFourDecimals() {
        Account account = new Account("LC-CHK-100000000005", customer, AccountType.CHECKING, new BigDecimal("5000"));

        assertThatThrownBy(() -> account.updateDailyLimit(new BigDecimal("-1.00")))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> account.updateDailyLimit(new BigDecimal("100.12345")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("4 decimal places");

        account.updateDailyLimit(new BigDecimal("75000.50"));
        assertThat(account.getDailyLimit()).isEqualByComparingTo("75000.5000");
    }

    @Test
    void accountNumberGeneratorFormatsCheckingAndSavingsAndRejectsSystemCash() {
        AccountNumberGenerator generator = new AccountNumberGenerator();

        String checking = generator.generate(AccountType.CHECKING);
        String savings = generator.generate(AccountType.SAVINGS);

        assertThat(checking).matches("^LC-CHK-\\d{12}$");
        assertThat(savings).matches("^LC-SAV-\\d{12}$");
        assertThatThrownBy(() -> generator.generate(AccountType.SYSTEM_CASH))
                .isInstanceOf(IllegalArgumentException.class);
    }
}