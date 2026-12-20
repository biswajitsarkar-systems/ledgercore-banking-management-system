package io.github.biswajitsarkarsystems.ledgercore.ledger.domain;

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
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "transactions")
public class LedgerTransaction {

    private static final int MAX_REFERENCE_LENGTH = 64;
    private static final int MAX_DESCRIPTION_LENGTH = 255;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "reference_id", nullable = false, length = 64, unique = true)
    private String referenceId;

    @Enumerated(EnumType.STRING)
    @Column(
            name = "type",
            nullable = false,
            columnDefinition = "ENUM('TRANSFER', 'DEPOSIT', 'WITHDRAWAL', 'REVERSAL')")
    private TransactionType type;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reverses_transaction_id")
    private LedgerTransaction reversesTransaction;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "initiated_by", nullable = false)
    private User initiatedBy;

    @Column(name = "description", length = 255)
    private String description;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected LedgerTransaction() {
    }

    private LedgerTransaction(
            String referenceId,
            TransactionType type,
            LedgerTransaction reversesTransaction,
            User initiatedBy,
            String description) {
        if (referenceId == null || referenceId.isBlank()) {
            throw new IllegalArgumentException("Transaction referenceId must not be blank.");
        }
        String trimmedRef = referenceId.trim();
        if (trimmedRef.length() > MAX_REFERENCE_LENGTH) {
            throw new IllegalArgumentException("Transaction referenceId must be at most 64 characters.");
        }
        if (type == null) {
            throw new IllegalArgumentException("Transaction type is required.");
        }
        if (initiatedBy == null) {
            throw new IllegalArgumentException("Initiating user is required.");
        }
        if (type == TransactionType.REVERSAL && reversesTransaction == null) {
            throw new IllegalArgumentException("Reversal transaction must reference the original transaction.");
        }
        if (type != TransactionType.REVERSAL && reversesTransaction != null) {
            throw new IllegalArgumentException("Only REVERSAL transactions may reference another transaction.");
        }

        String normalizedDescription = normalizeDescription(description);

        this.referenceId = trimmedRef;
        this.type = type;
        this.reversesTransaction = reversesTransaction;
        this.initiatedBy = initiatedBy;
        this.description = normalizedDescription;
    }

    public static LedgerTransaction standard(
            String referenceId,
            TransactionType type,
            User initiatedBy,
            String description) {
        if (type == TransactionType.REVERSAL) {
            throw new IllegalArgumentException("Use LedgerTransaction.reversal(...) for reversal transactions.");
        }
        return new LedgerTransaction(referenceId, type, null, initiatedBy, description);
    }

    public static LedgerTransaction reversal(
            String referenceId,
            LedgerTransaction originalTransaction,
            User initiatedBy,
            String description) {
        if (originalTransaction == null) {
            throw new IllegalArgumentException("Original transaction is required for reversal.");
        }
        if (originalTransaction.getType() == TransactionType.REVERSAL) {
            throw new IllegalStateException("A reversal transaction cannot be reversed again.");
        }
        return new LedgerTransaction(
                referenceId, TransactionType.REVERSAL, originalTransaction, initiatedBy, description);
    }

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    private static String normalizeDescription(String rawDescription) {
        if (rawDescription == null) {
            return null;
        }
        String trimmed = rawDescription.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_DESCRIPTION_LENGTH) {
            throw new IllegalArgumentException("Description must be at most 255 characters.");
        }
        return trimmed;
    }

    public Long getId() {
        return id;
    }

    public String getReferenceId() {
        return referenceId;
    }

    public TransactionType getType() {
        return type;
    }

    public LedgerTransaction getReversesTransaction() {
        return reversesTransaction;
    }

    public User getInitiatedBy() {
        return initiatedBy;
    }

    public String getDescription() {
        return description;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}