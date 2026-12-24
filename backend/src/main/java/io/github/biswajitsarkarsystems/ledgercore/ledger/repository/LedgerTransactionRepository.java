package io.github.biswajitsarkarsystems.ledgercore.ledger.repository;

import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.LedgerTransaction;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.TransactionType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LedgerTransactionRepository extends JpaRepository<LedgerTransaction, Long> {

    Optional<LedgerTransaction> findByReferenceId(String referenceId);

    boolean existsByReversesTransactionId(Long reversesTransactionId);

    @Query(
            value = """
                    SELECT t
                    FROM LedgerTransaction t
                    WHERE (:ownerUserId IS NULL OR EXISTS (
                              SELECT 1 FROM LedgerEntry oe
                              WHERE oe.transaction.id = t.id
                                AND oe.account.owner.id = :ownerUserId
                          ))
                      AND (:accountId IS NULL OR EXISTS (
                              SELECT 1 FROM LedgerEntry ae
                              WHERE ae.transaction.id = t.id
                                AND ae.account.id = :accountId
                          ))
                      AND (:type IS NULL OR t.type = :type)
                      AND (:fromInstant IS NULL OR t.createdAt >= :fromInstant)
                      AND (:toInstant IS NULL OR t.createdAt <= :toInstant)
                      AND ((:minAmount IS NULL AND :maxAmount IS NULL) OR EXISTS (
                              SELECT 1 FROM LedgerEntry ame
                              WHERE ame.transaction.id = t.id
                                AND (:minAmount IS NULL OR ame.amount >= :minAmount)
                                AND (:maxAmount IS NULL OR ame.amount <= :maxAmount)
                          ))
                      AND (:keywordPattern IS NULL
                           OR LOWER(t.referenceId) LIKE :keywordPattern
                           OR (t.description IS NOT NULL AND LOWER(t.description) LIKE :keywordPattern)
                           OR EXISTS (
                               SELECT 1 FROM LedgerEntry qe
                               WHERE qe.transaction.id = t.id
                                 AND LOWER(qe.account.accountNumber) LIKE :keywordPattern
                           ))
                    """,
            countQuery = """
                    SELECT COUNT(t)
                    FROM LedgerTransaction t
                    WHERE (:ownerUserId IS NULL OR EXISTS (
                              SELECT 1 FROM LedgerEntry oe
                              WHERE oe.transaction.id = t.id
                                AND oe.account.owner.id = :ownerUserId
                          ))
                      AND (:accountId IS NULL OR EXISTS (
                              SELECT 1 FROM LedgerEntry ae
                              WHERE ae.transaction.id = t.id
                                AND ae.account.id = :accountId
                          ))
                      AND (:type IS NULL OR t.type = :type)
                      AND (:fromInstant IS NULL OR t.createdAt >= :fromInstant)
                      AND (:toInstant IS NULL OR t.createdAt <= :toInstant)
                      AND ((:minAmount IS NULL AND :maxAmount IS NULL) OR EXISTS (
                              SELECT 1 FROM LedgerEntry ame
                              WHERE ame.transaction.id = t.id
                                AND (:minAmount IS NULL OR ame.amount >= :minAmount)
                                AND (:maxAmount IS NULL OR ame.amount <= :maxAmount)
                          ))
                      AND (:keywordPattern IS NULL
                           OR LOWER(t.referenceId) LIKE :keywordPattern
                           OR (t.description IS NOT NULL AND LOWER(t.description) LIKE :keywordPattern)
                           OR EXISTS (
                               SELECT 1 FROM LedgerEntry qe
                               WHERE qe.transaction.id = t.id
                                 AND LOWER(qe.account.accountNumber) LIKE :keywordPattern
                           ))
                    """)
    Page<LedgerTransaction> searchTransactions(
            @Param("ownerUserId") Long ownerUserId,
            @Param("accountId") Long accountId,
            @Param("type") TransactionType type,
            @Param("fromInstant") Instant fromInstant,
            @Param("toInstant") Instant toInstant,
            @Param("minAmount") BigDecimal minAmount,
            @Param("maxAmount") BigDecimal maxAmount,
            @Param("keywordPattern") String keywordPattern,
            Pageable pageable);
}