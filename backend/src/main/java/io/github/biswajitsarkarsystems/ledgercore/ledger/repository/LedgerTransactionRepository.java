package io.github.biswajitsarkarsystems.ledgercore.ledger.repository;

import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.LedgerTransaction;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerTransactionRepository extends JpaRepository<LedgerTransaction, Long> {

    Optional<LedgerTransaction> findByReferenceId(String referenceId);

    boolean existsByReversesTransactionId(Long reversesTransactionId);
}