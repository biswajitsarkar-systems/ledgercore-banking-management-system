package io.github.biswajitsarkarsystems.ledgercore.account.repository;

import io.github.biswajitsarkarsystems.ledgercore.account.domain.Account;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountStatus;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountType;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountRepository extends JpaRepository<Account, Long> {

    Optional<Account> findByAccountNumber(String accountNumber);

    boolean existsByAccountNumber(String accountNumber);

    List<Account> findAllByOwnerIdOrderByCreatedAtDesc(Long ownerId);

    Optional<Account> findByIdAndOwnerId(Long id, Long ownerId);

    List<Account> findAllByTypeNotOrderByCreatedAtDesc(AccountType excludedType);

    List<Account> findAllByTypeNotAndStatusOrderByCreatedAtDesc(AccountType excludedType, AccountStatus status);

    Optional<Account> findFirstByType(AccountType type);

    @Query("SELECT a.id FROM Account a WHERE a.type = :type")
    Optional<Long> findIdByType(@Param("type") AccountType type);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Account a WHERE a.id = :id")
    Optional<Account> findLockedById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Account a WHERE a.id IN :ids ORDER BY a.id ASC")
    List<Account> findLockedAllByIdInOrderByIdAsc(@Param("ids") Collection<Long> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Account a WHERE a.type = :type")
    Optional<Account> findLockedByType(@Param("type") AccountType type);
}