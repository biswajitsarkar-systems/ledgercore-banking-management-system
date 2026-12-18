package io.github.biswajitsarkarsystems.ledgercore.account.domain;

import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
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
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "accounts")
public class Account {

    public static final String CURRENCY_INR = "INR";
    public static final int MONEY_SCALE = 4;
    public static final BigDecimal ZERO_INR = BigDecimal.ZERO.setScale(MONEY_SCALE, RoundingMode.HALF_EVEN);
    public static final BigDecimal DEFAULT_DAILY_LIMIT = new BigDecimal("50000.0000");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_number", nullable = false, length = 32, unique = true)
    private String accountNumber;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_user_id", nullable = false)
    private User owner;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, columnDefinition = "ENUM('CHECKING', 'SAVINGS', 'SYSTEM_CASH')")
    private AccountType type;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3, columnDefinition = "CHAR(3)")
    private String currency = CURRENCY_INR;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, columnDefinition = "ENUM('ACTIVE', 'FROZEN', 'CLOSED')")
    private AccountStatus status = AccountStatus.ACTIVE;

    @Column(name = "balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal balance = ZERO_INR;

    @Column(name = "daily_limit", nullable = false, precision = 19, scale = 4)
    private BigDecimal dailyLimit = DEFAULT_DAILY_LIMIT;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Account() {
    }

    public Account(String accountNumber, User owner, AccountType type, BigDecimal dailyLimit) {
        if (accountNumber == null || accountNumber.isBlank()) {
            throw new IllegalArgumentException("Account number must not be blank.");
        }
        if (owner == null) {
            throw new IllegalArgumentException("Account owner is required.");
        }
        if (type == null) {
            throw new IllegalArgumentException("Account type is required.");
        }
        this.accountNumber = accountNumber.trim();
        this.owner = owner;
        this.type = type;
        this.currency = CURRENCY_INR;
        this.status = AccountStatus.ACTIVE;
        this.balance = ZERO_INR;
        this.dailyLimit = normalizeAmount(
                dailyLimit != null ? dailyLimit : DEFAULT_DAILY_LIMIT,
                true,
                "Daily limit");
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public boolean isSystemCash() {
        return this.type == AccountType.SYSTEM_CASH;
    }

    public boolean isActive() {
        return this.status == AccountStatus.ACTIVE;
    }

    public void freeze() {
        if (isSystemCash()) {
            throw new IllegalStateException("SYSTEM_CASH account cannot be frozen.");
        }
        if (this.status == AccountStatus.CLOSED) {
            throw new IllegalStateException("Closed account cannot be frozen.");
        }
        if (this.status == AccountStatus.FROZEN) {
            throw new IllegalStateException("Account is already frozen.");
        }
        this.status = AccountStatus.FROZEN;
    }

    public void unfreeze() {
        if (isSystemCash()) {
            throw new IllegalStateException("SYSTEM_CASH account status cannot be modified.");
        }
        if (this.status != AccountStatus.FROZEN) {
            throw new IllegalStateException("Only a frozen account can be unfrozen.");
        }
        this.status = AccountStatus.ACTIVE;
    }

    public void close() {
        if (isSystemCash()) {
            throw new IllegalStateException("SYSTEM_CASH account cannot be closed.");
        }
        if (this.status == AccountStatus.CLOSED) {
            throw new IllegalStateException("Account is already closed.");
        }
        if (this.balance.compareTo(BigDecimal.ZERO) != 0) {
            throw new IllegalStateException("Account balance must be 0.0000 INR before closing.");
        }
        this.status = AccountStatus.CLOSED;
    }

    public void updateDailyLimit(BigDecimal newLimit) {
        if (isSystemCash()) {
            throw new IllegalStateException("SYSTEM_CASH daily limit cannot be modified.");
        }
        if (this.status == AccountStatus.CLOSED) {
            throw new IllegalStateException("Cannot update daily limit of a closed account.");
        }
        this.dailyLimit = normalizeAmount(newLimit, true, "Daily limit");
    }

    public void credit(BigDecimal amount) {
        BigDecimal normalized = normalizeAmount(amount, false, "Credit amount");
        this.balance = this.balance.add(normalized).setScale(MONEY_SCALE, RoundingMode.HALF_EVEN);
    }

    public void debit(BigDecimal amount) {
        BigDecimal normalized = normalizeAmount(amount, false, "Debit amount");
        BigDecimal updated = this.balance.subtract(normalized).setScale(MONEY_SCALE, RoundingMode.HALF_EVEN);
        if (!isSystemCash() && updated.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalStateException("Insufficient account balance.");
        }
        this.balance = updated;
    }

    private BigDecimal normalizeAmount(BigDecimal value, boolean allowZero, String fieldName) {
        if (value == null) {
            throw new IllegalArgumentException(fieldName + " is required.");
        }
        if (allowZero ? value.compareTo(BigDecimal.ZERO) < 0 : value.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(
                    allowZero ? fieldName + " must be non-negative." : fieldName + " must be positive.");
        }
        if (value.stripTrailingZeros().scale() > MONEY_SCALE) {
            throw new IllegalArgumentException(
                    fieldName + " supports at most " + MONEY_SCALE + " decimal places.");
        }
        return value.setScale(MONEY_SCALE, RoundingMode.HALF_EVEN);
    }

    public Long getId() {
        return id;
    }

    public String getAccountNumber() {
        return accountNumber;
    }

    public User getOwner() {
        return owner;
    }

    public AccountType getType() {
        return type;
    }

    public String getCurrency() {
        return currency;
    }

    public AccountStatus getStatus() {
        return status;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public BigDecimal getDailyLimit() {
        return dailyLimit;
    }

    public Long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}