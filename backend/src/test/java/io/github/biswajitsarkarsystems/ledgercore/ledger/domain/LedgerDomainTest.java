package io.github.biswajitsarkarsystems.ledgercore.ledger.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.biswajitsarkarsystems.ledgercore.account.domain.Account;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountType;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LedgerDomainTest {

    private User customer;
    private Account sourceAccount;
    private Account destinationAccount;

    @BeforeEach
    void setUp() {
        customer = new User("biswajit", "biswajit@example.com", "hash", "Biswajit Sarkar", UserRole.CUSTOMER, true);
        sourceAccount = new Account("LC-CHK-100000000001", customer, AccountType.CHECKING, new BigDecimal("50000"));
        destinationAccount = new Account("LC-SAV-100000000002", customer, AccountType.SAVINGS, new BigDecimal("50000"));
    }

    @Test
    void standardTransactionTrimsFieldsAndLeavesReversalLinkNull() {
        LedgerTransaction tx = LedgerTransaction.standard(
                "  TXN-2026-0001  ",
                TransactionType.TRANSFER,
                customer,
                "  Rent payment  ");

        assertThat(tx.getReferenceId()).isEqualTo("TXN-2026-0001");
        assertThat(tx.getType()).isEqualTo(TransactionType.TRANSFER);
        assertThat(tx.getReversesTransaction()).isNull();
        assertThat(tx.getInitiatedBy()).isSameAs(customer);
        assertThat(tx.getDescription()).isEqualTo("Rent payment");
    }

    @Test
    void standardFactoryRejectsReversalTypeAndBlankDescriptionBecomesNull() {
        assertThatThrownBy(() -> LedgerTransaction.standard(
                "TXN-REV-0001", TransactionType.REVERSAL, customer, "Invalid"))
                .isInstanceOf(IllegalArgumentException.class);

        LedgerTransaction deposit = LedgerTransaction.standard(
                "TXN-DEP-0001", TransactionType.DEPOSIT, customer, "   ");
        assertThat(deposit.getDescription()).isNull();
    }

    @Test
    void reversalLinksOriginalTransactionAndBlocksReversingAReversal() {
        LedgerTransaction original = LedgerTransaction.standard(
                "TXN-TRF-0001", TransactionType.TRANSFER, customer, "Original transfer");
        LedgerTransaction reversal = LedgerTransaction.reversal(
                "TXN-REV-0001", original, customer, "Dispute reversal");

        assertThat(reversal.getType()).isEqualTo(TransactionType.REVERSAL);
        assertThat(reversal.getReversesTransaction()).isSameAs(original);

        assertThatThrownBy(() -> LedgerTransaction.reversal("TXN-REV-0002", reversal, customer, "Double reversal"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("cannot be reversed again");
    }

    @Test
    void doubleEntryDebitAndCreditNormalizeToFourScaleAndSumToZero() {
        LedgerTransaction tx = LedgerTransaction.standard(
                "TXN-TRF-0002", TransactionType.TRANSFER, customer, "Internal move");

        LedgerEntry debitEntry = LedgerEntry.debit(tx, sourceAccount, new BigDecimal("1250.5"));
        LedgerEntry creditEntry = LedgerEntry.credit(tx, destinationAccount, new BigDecimal("1250.50"));

        assertThat(debitEntry.getCurrency()).isEqualTo("INR");
        assertThat(debitEntry.getAmount()).isEqualByComparingTo("1250.5000");
        assertThat(debitEntry.getAmount().scale()).isEqualTo(4);
        assertThat(debitEntry.signedAmount()).isEqualByComparingTo("-1250.5000");

        assertThat(creditEntry.getCurrency()).isEqualTo("INR");
        assertThat(creditEntry.getAmount()).isEqualByComparingTo("1250.5000");
        assertThat(creditEntry.signedAmount()).isEqualByComparingTo("1250.5000");

        BigDecimal netSum = debitEntry.signedAmount().add(creditEntry.signedAmount());
        assertThat(netSum).isEqualByComparingTo("0.0000");
    }

    @Test
    void ledgerEntryRejectsZeroNegativeAndMoreThanFourDecimalPlaces() {
        LedgerTransaction tx = LedgerTransaction.standard(
                "TXN-DEP-0002", TransactionType.DEPOSIT, customer, "Test");

        assertThatThrownBy(() -> LedgerEntry.credit(tx, destinationAccount, BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("greater than 0.0000");

        assertThatThrownBy(() -> LedgerEntry.debit(tx, sourceAccount, new BigDecimal("-10.00")))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> LedgerEntry.credit(tx, destinationAccount, new BigDecimal("10.12345")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("4 decimal places");
    }
}