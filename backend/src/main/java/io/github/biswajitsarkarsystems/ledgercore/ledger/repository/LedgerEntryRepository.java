package io.github.biswajitsarkarsystems.ledgercore.ledger.repository;

import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.EntryDirection;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.LedgerEntry;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.TransactionType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    @Query("""
            SELECT DISTINCT e.account.id
            FROM LedgerEntry e
            WHERE e.transaction.id = :transactionId
            ORDER BY e.account.id ASC
            """)
    List<Long> findDistinctAccountIdsByTransactionIdOrderByAccountIdAsc(
            @Param("transactionId") Long transactionId);

    @Query("""
            SELECT e
            FROM LedgerEntry e
            JOIN FETCH e.account
            WHERE e.transaction.id = :transactionId
            ORDER BY e.id ASC
            """)
    List<LedgerEntry> findAllByTransactionIdWithAccount(@Param("transactionId") Long transactionId);

    @Query("""
            SELECT e
            FROM LedgerEntry e
            JOIN FETCH e.account
            JOIN FETCH e.transaction
            WHERE e.transaction.id IN :transactionIds
            ORDER BY e.id ASC
            """)
    List<LedgerEntry> findAllByTransactionIdInWithAccount(
            @Param("transactionIds") Collection<Long> transactionIds);

    @Query(
            value = """
                    SELECT e
                    FROM LedgerEntry e
                    JOIN FETCH e.transaction
                    JOIN FETCH e.account
                    WHERE e.account.id = :accountId
                    ORDER BY e.createdAt DESC, e.id DESC
                    """,
            countQuery = """
                    SELECT COUNT(e)
                    FROM LedgerEntry e
                    WHERE e.account.id = :accountId
                    """)
    Page<LedgerEntry> findPageByAccountId(@Param("accountId") Long accountId, Pageable pageable);

    @Query("""
            SELECT COALESCE(SUM(e.amount), 0)
            FROM LedgerEntry e
            JOIN e.transaction t
            WHERE e.account.id = :accountId
              AND e.direction = :direction
              AND t.type IN :types
              AND e.createdAt >= :windowStart
              AND e.createdAt < :windowEnd
            """)
    BigDecimal sumAmountByAccountAndDirectionAndTypesInWindow(
            @Param("accountId") Long accountId,
            @Param("direction") EntryDirection direction,
            @Param("types") Collection<TransactionType> types,
            @Param("windowStart") Instant windowStart,
            @Param("windowEnd") Instant windowEnd);

    @Query("""
            SELECT e.account.id AS accountId,
                   COALESCE(SUM(e.amount), 0) AS totalAmount
            FROM LedgerEntry e
            JOIN e.transaction t
            WHERE e.account.id IN :accountIds
              AND e.direction = :direction
              AND t.type IN :types
              AND e.createdAt >= :windowStart
              AND e.createdAt < :windowEnd
            GROUP BY e.account.id
            """)
    List<AccountAmountSum> sumAmountByAccountIdsAndDirectionAndTypesInWindow(
            @Param("accountIds") Collection<Long> accountIds,
            @Param("direction") EntryDirection direction,
            @Param("types") Collection<TransactionType> types,
            @Param("windowStart") Instant windowStart,
            @Param("windowEnd") Instant windowEnd);

    @Query("""
            SELECT e.direction AS direction,
                   e.amount AS amount,
                   e.createdAt AS createdAt
            FROM LedgerEntry e
            WHERE e.account.id IN :accountIds
              AND e.createdAt >= :windowStart
              AND e.createdAt < :windowEnd
            ORDER BY e.createdAt ASC
            """)
    List<CashflowEntryProjection> findCashflowEntriesByAccountIdsInWindow(
            @Param("accountIds") Collection<Long> accountIds,
            @Param("windowStart") Instant windowStart,
            @Param("windowEnd") Instant windowEnd);

    @Query("""
            SELECT SUM(CASE WHEN e.direction = :creditDirection THEN e.amount ELSE -e.amount END)
            FROM LedgerEntry e
            """)
    BigDecimal calculateGlobalSignedBalance(@Param("creditDirection") EntryDirection creditDirection);

    @Query("""
            SELECT SUM(CASE WHEN e.direction = :creditDirection THEN e.amount ELSE -e.amount END)
            FROM LedgerEntry e
            WHERE e.account.id = :accountId
            """)
    BigDecimal calculateAccountSignedBalance(
            @Param("accountId") Long accountId,
            @Param("creditDirection") EntryDirection creditDirection);

    @Query("""
            SELECT e.account.id AS accountId,
                   SUM(CASE WHEN e.direction = :creditDirection THEN e.amount ELSE -e.amount END) AS netBalance
            FROM LedgerEntry e
            GROUP BY e.account.id
            """)
    List<AccountLedgerSum> calculateAllAccountSignedBalances(
            @Param("creditDirection") EntryDirection creditDirection);

    interface AccountLedgerSum {
        Long getAccountId();

        BigDecimal getNetBalance();
    }

    interface AccountAmountSum {
        Long getAccountId();

        BigDecimal getTotalAmount();
    }

    interface CashflowEntryProjection {
        EntryDirection getDirection();

        BigDecimal getAmount();

        Instant getCreatedAt();
    }
}