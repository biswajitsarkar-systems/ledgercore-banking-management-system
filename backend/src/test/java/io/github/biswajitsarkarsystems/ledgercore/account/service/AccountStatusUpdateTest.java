package io.github.biswajitsarkarsystems.ledgercore.account.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import io.github.biswajitsarkarsystems.ledgercore.account.domain.Account;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountStatus;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountType;
import io.github.biswajitsarkarsystems.ledgercore.account.dto.AccountDtos.AccountResponse;
import io.github.biswajitsarkarsystems.ledgercore.account.repository.AccountRepository;
import io.github.biswajitsarkarsystems.ledgercore.security.AuthenticatedUser;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import io.github.biswajitsarkarsystems.ledgercore.user.repository.UserRepository;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class AccountStatusUpdateTest {

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private AccountNumberGenerator accountNumberGenerator;

    private AccountService accountService;
    private AuthenticatedUser customer;
    private AuthenticatedUser admin;
    private Account account;

    @BeforeEach
    void setUp() {
        accountService = new AccountService(accountRepository, userRepository, accountNumberGenerator);
        customer = new AuthenticatedUser(10L, "alice", "alice@test.local", UserRole.CUSTOMER);
        admin = new AuthenticatedUser(1L, "admin", "admin@test.local", UserRole.ADMIN);

        User owner = new User("alice", "alice@test.local", "hash", "Alice", UserRole.CUSTOMER, true);
        ReflectionTestUtils.setField(owner, "id", 10L);

        account = new Account("LC-CHK-100000000001", owner, AccountType.CHECKING, new BigDecimal("50000.0000"));
        ReflectionTestUtils.setField(account, "id", 5L);
    }

    @Test
    void customerCannotFreezeOrUnfreezeViaStatusPatch() {
        assertThatThrownBy(() -> accountService.updateAccountStatus(5L, AccountStatus.FROZEN, customer))
                .isInstanceOf(AccessDeniedException.class);

        assertThatThrownBy(() -> accountService.updateAccountStatus(5L, AccountStatus.ACTIVE, customer))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void customerCanCloseOwnZeroBalanceAccountViaStatusPatch() {
        when(accountRepository.findLockedById(5L)).thenReturn(Optional.of(account));
        when(accountRepository.save(any(Account.class))).thenAnswer(inv -> inv.getArgument(0));

        AccountResponse response = accountService.updateAccountStatus(5L, AccountStatus.CLOSED, customer);

        assertThat(response.status()).isEqualTo(AccountStatus.CLOSED);
    }

    @Test
    void adminCanFreezeAndUnfreezeViaStatusPatch() {
        when(accountRepository.findLockedById(5L)).thenReturn(Optional.of(account));
        when(accountRepository.save(any(Account.class))).thenAnswer(inv -> inv.getArgument(0));

        AccountResponse frozen = accountService.updateAccountStatus(5L, AccountStatus.FROZEN, admin);
        assertThat(frozen.status()).isEqualTo(AccountStatus.FROZEN);

        AccountResponse unfrozen = accountService.updateAccountStatus(5L, AccountStatus.ACTIVE, admin);
        assertThat(unfrozen.status()).isEqualTo(AccountStatus.ACTIVE);
    }
}