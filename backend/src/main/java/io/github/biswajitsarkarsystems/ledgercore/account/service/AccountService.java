package io.github.biswajitsarkarsystems.ledgercore.account.service;

import io.github.biswajitsarkarsystems.ledgercore.account.domain.Account;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountStatus;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountType;
import io.github.biswajitsarkarsystems.ledgercore.account.dto.AccountDtos.AccountResponse;
import io.github.biswajitsarkarsystems.ledgercore.account.dto.AccountDtos.CreateAccountRequest;
import io.github.biswajitsarkarsystems.ledgercore.account.dto.AccountDtos.UpdateDailyLimitRequest;
import io.github.biswajitsarkarsystems.ledgercore.account.repository.AccountRepository;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.BusinessRuleException;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.ResourceNotFoundException;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.UnauthorizedException;
import io.github.biswajitsarkarsystems.ledgercore.security.AuthenticatedUser;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import io.github.biswajitsarkarsystems.ledgercore.user.repository.UserRepository;
import java.util.List;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {

    private static final int MAX_GENERATION_ATTEMPTS = 5;

    private final AccountRepository accountRepository;
    private final UserRepository userRepository;
    private final AccountNumberGenerator accountNumberGenerator;

    public AccountService(
            AccountRepository accountRepository,
            UserRepository userRepository,
            AccountNumberGenerator accountNumberGenerator) {
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.accountNumberGenerator = accountNumberGenerator;
    }

    @Transactional
    public AccountResponse createAccount(Long ownerUserId, CreateAccountRequest request) {
        if (request == null || request.type() == null) {
            throw new IllegalArgumentException("Account type is required.");
        }
        if (request.type() == AccountType.SYSTEM_CASH) {
            throw new IllegalArgumentException("Only CHECKING or SAVINGS accounts can be opened.");
        }

        User owner = userRepository.findById(ownerUserId)
                .filter(User::isEnabled)
                .orElseThrow(() -> new UnauthorizedException("Authenticated user account was not found or disabled."));

        String accountNumber = generateUniqueAccountNumber(request.type());
        Account account = new Account(accountNumber, owner, request.type(), null);
        Account saved = accountRepository.save(account);
        return AccountResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> getMyAccounts(Long ownerUserId) {
        return accountRepository.findAllByOwnerIdOrderByCreatedAtDesc(ownerUserId)
                .stream()
                .map(AccountResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public AccountResponse getAccountById(Long accountId, AuthenticatedUser principal) {
        Account account = principal.role() == UserRole.ADMIN
                ? accountRepository.findById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found."))
                : accountRepository.findByIdAndOwnerId(accountId, principal.id())
                .orElseThrow(() -> new ResourceNotFoundException("Account not found."));

        return AccountResponse.from(account);
    }

    @Transactional
    public AccountResponse updateAccountStatus(
            Long accountId,
            AccountStatus targetStatus,
            AuthenticatedUser principal) {
        if (targetStatus == null) {
            throw new IllegalArgumentException("Target account status is required.");
        }
        return switch (targetStatus) {
            case CLOSED -> closeAccount(accountId, principal);
            case FROZEN -> {
                if (principal.role() != UserRole.ADMIN) {
                    throw new AccessDeniedException("Only administrators can freeze accounts.");
                }
                yield freezeAccount(accountId);
            }
            case ACTIVE -> {
                if (principal.role() != UserRole.ADMIN) {
                    throw new AccessDeniedException("Only administrators can unfreeze accounts.");
                }
                yield unfreezeAccount(accountId);
            }
        };
    }

    @Transactional
    public AccountResponse closeAccount(Long accountId, AuthenticatedUser principal) {
        Account account = accountRepository.findLockedById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found."));

        if (principal.role() != UserRole.ADMIN && !account.getOwner().getId().equals(principal.id())) {
            throw new ResourceNotFoundException("Account not found.");
        }

        if (principal.role() != UserRole.ADMIN && account.getStatus() != AccountStatus.ACTIVE) {
            throw new BusinessRuleException("Only an ACTIVE account can be closed.");
        }

        try {
            account.close();
        } catch (IllegalStateException ex) {
            throw new BusinessRuleException(ex.getMessage());
        }

        Account saved = accountRepository.save(account);
        return AccountResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> listAllCustomerAccounts(AccountStatus status) {
        List<Account> accounts = (status == null)
                ? accountRepository.findAllByTypeNotOrderByCreatedAtDesc(AccountType.SYSTEM_CASH)
                : accountRepository.findAllByTypeNotAndStatusOrderByCreatedAtDesc(AccountType.SYSTEM_CASH, status);

        return accounts.stream()
                .map(AccountResponse::from)
                .toList();
    }

    @Transactional
    public AccountResponse freezeAccount(Long accountId) {
        Account account = accountRepository.findLockedById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found."));

        try {
            account.freeze();
        } catch (IllegalStateException ex) {
            throw new BusinessRuleException(ex.getMessage());
        }

        Account saved = accountRepository.save(account);
        return AccountResponse.from(saved);
    }

    @Transactional
    public AccountResponse unfreezeAccount(Long accountId) {
        Account account = accountRepository.findLockedById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found."));

        try {
            account.unfreeze();
        } catch (IllegalStateException ex) {
            throw new BusinessRuleException(ex.getMessage());
        }

        Account saved = accountRepository.save(account);
        return AccountResponse.from(saved);
    }

    @Transactional
    public AccountResponse updateDailyLimit(Long accountId, UpdateDailyLimitRequest request) {
        if (request == null || request.dailyLimit() == null) {
            throw new IllegalArgumentException("Daily limit is required.");
        }

        Account account = accountRepository.findLockedById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found."));

        try {
            account.updateDailyLimit(request.dailyLimit());
        } catch (IllegalStateException ex) {
            throw new BusinessRuleException(ex.getMessage());
        }

        Account saved = accountRepository.save(account);
        return AccountResponse.from(saved);
    }

    private String generateUniqueAccountNumber(AccountType type) {
        for (int attempt = 0; attempt < MAX_GENERATION_ATTEMPTS; attempt++) {
            String candidate = accountNumberGenerator.generate(type);
            if (!accountRepository.existsByAccountNumber(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Unable to generate a unique account number.");
    }
}