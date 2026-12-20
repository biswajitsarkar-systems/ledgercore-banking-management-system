package io.github.biswajitsarkarsystems.ledgercore.ledger.domain;

import io.github.biswajitsarkarsystems.ledgercore.account.domain.Account;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "ledger_entries")
public class LedgerEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "transaction_id", nullable = false)
    private LedgerTransaction transaction;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private Account account;

    @Enumerated(EnumType.STRING)
    @Column(name = "direction", nullable = false, columnDefinition = "ENUM('DEBIT', 'CREDIT')")
    private EntryDirection direction;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3, columnDefinition = "CHAR(3)")
    private String currency = Account.CURRENCY_INR;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected LedgerEntry() {
    }

    private LedgerEntry(
            LedgerTransaction transaction,
            Account account,
            EntryDirection direction,
            BigDecimal amount) {
        if (transaction == null) {
            throw new IllegalArgumentException("Ledger transaction is required.");
        }
        if (account == null) {
            throw new IllegalArgumentException("Ledger account is required.");
        }
        if (direction == null) {
            throw new IllegalArgumentException("Entry direction is required.");
        }
        this.transaction = transaction;
        this.account = account;
        this.direction = direction;
        this.amount = normalizePositiveAmount(amount);
        this.currency = Account.CURRENCY_INR;
    }

    public static LedgerEntry debit(LedgerTransaction transaction, Account account, BigDecimal amount) {
        return new LedgerEntry(transaction, account, EntryDirection.DEBIT, amount);
    }

    public static LedgerEntry credit(LedgerTransaction transaction, Account account, BigDecimal amount) {
        return new LedgerEntry(transaction, account, EntryDirection.CREDIT, amount);
    }

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    public BigDecimal signedAmount() {
        return direction == EntryDirection.CREDIT ? amount : amount.negate();
    }

    private static BigDecimal normalizePositiveAmount(BigDecimal value) {
        if (value == null) {
            throw new IllegalArgumentException("Amount is required.");
        }
        if (value.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Amount must be greater than 0.0000 INR.");
        }
        if (value.stripTrailingZeros().scale() > Account.MONEY_SCALE) {
            throw new IllegalArgumentException(
                    "Amount supports at most " + Account.MONEY_SCALE + " decimal places.");
        }
        return value.setScale(Account.MONEY_SCALE, RoundingMode.HALF_EVEN);
    }

    public Long getId() {
        return id;
    }

    public LedgerTransaction getTransaction() {
        return transaction;
    }

    public Account getAccount() {
        return account;
    }

    public EntryDirection getDirection() {
        return direction;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}