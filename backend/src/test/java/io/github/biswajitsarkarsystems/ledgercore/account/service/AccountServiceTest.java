package io.github.biswajitsarkarsystems.ledgercore.account.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.biswajitsarkarsystems.ledgercore.account.domain.Account;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountStatus;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountType;
import io.github.biswajitsarkarsystems.ledgercore.account.dto.AccountDtos.AccountResponse;
import io.github.biswajitsarkarsystems.ledgercore.account.dto.AccountDtos.CreateAccountRequest;
import io.github.biswajitsarkarsystems.ledgercore.account.dto.AccountDtos.UpdateDailyLimitRequest;
import io.github.biswajitsarkarsystems.ledgercore.account.repository.AccountRepository;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.BusinessRuleException;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.ResourceNotFoundException;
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
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class AccountServiceTest {

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private AccountNumberGenerator accountNumberGenerator;

    private AccountService accountService;
    private User owner;
    private AuthenticatedUser ownerPrincipal;
    private AuthenticatedUser otherCustomerPrincipal;
    private AuthenticatedUser adminPrincipal;

    @BeforeEach
    void setUp() {
        accountService = new AccountService(accountRepository, userRepository, accountNumberGenerator);

        owner = new User("biswajit", "biswajit@example.com", "hash", "Biswajit Sarkar", UserRole.CUSTOMER, true);
        ReflectionTestUtils.setField(owner, "id", 10L);

        ownerPrincipal = new AuthenticatedUser(10L, "biswajit", "biswajit@example.com", UserRole.CUSTOMER);
        otherCustomerPrincipal = new AuthenticatedUser(99L, "other", "other@example.com", UserRole.CUSTOMER);
        adminPrincipal = new AuthenticatedUser(2L, "admin", "admin@ledgercore.local", UserRole.ADMIN);
    }

    @Test
    void createAccountGeneratesUniqueNumberAndDefaultsToActiveInrAndDefaultDailyLimit() {
        when(userRepository.findById(10L)).thenReturn(Optional.of(owner));
        when(accountNumberGenerator.generate(AccountType.SAVINGS))
                .thenReturn("LC-SAV-000000000001", "LC-SAV-000000000002");
        when(accountRepository.existsByAccountNumber("LC-SAV-000000000001")).thenReturn(true);
        when(accountRepository.existsByAccountNumber("LC-SAV-000000000002")).thenReturn(false);
        when(accountRepository.save(any(Account.class))).thenAnswer(inv -> {
            Account saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 101L);
            return saved;
        });

        AccountResponse response = accountService.createAccount(
                10L, new CreateAccountRequest(AccountType.SAVINGS));

        assertThat(response.id()).isEqualTo(101L);
        assertThat(response.accountNumber()).isEqualTo("LC-SAV-000000000002");
        assertThat(response.ownerUserId()).isEqualTo(10L);
        assertThat(response.currency()).isEqualTo("INR");
        assertThat(response.status()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(response.balance()).isEqualByComparingTo("0.0000");
        assertThat(response.dailyLimit()).isEqualByComparingTo(Account.DEFAULT_DAILY_LIMIT);
    }

    @Test
    void createAccountRejectsSystemCashType() {
        assertThatThrownBy(() -> accountService.createAccount(
                10L, new CreateAccountRequest(AccountType.SYSTEM_CASH)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("CHECKING or SAVINGS");

        verifyNoInteractions(userRepository, accountRepository, accountNumberGenerator);
    }

    @Test
    void customerCannotCloseAnotherUsersAccount() {
        Account account = new Account("LC-CHK-100000000001", owner, AccountType.CHECKING, null);
        ReflectionTestUtils.setField(account, "id", 50L);
        when(accountRepository.findLockedById(50L)).thenReturn(Optional.of(account));

        assertThatThrownBy(() -> accountService.closeAccount(50L, otherCustomerPrincipal))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void closeAccountWithNonZeroBalanceThrowsBusinessRuleException() {
        Account account = new Account("LC-SAV-100000000002", owner, AccountType.SAVINGS, null);
        ReflectionTestUtils.setField(account, "id", 51L);
        account.credit(new BigDecimal("100.00"));
        when(accountRepository.findLockedById(51L)).thenReturn(Optional.of(account));

        assertThatThrownBy(() -> accountService.closeAccount(51L, ownerPrincipal))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("0.0000 INR");
    }

    @Test
    void adminFreezeUnfreezeUpdateDailyLimitAndCloseWorkEndToEnd() {
        Account account = new Account("LC-CHK-100000000003", owner, AccountType.CHECKING, new BigDecimal("50000"));
        ReflectionTestUtils.setField(account, "id", 52L);
        when(accountRepository.findLockedById(52L)).thenReturn(Optional.of(account));
        when(accountRepository.save(any(Account.class))).thenAnswer(inv -> inv.getArgument(0));

        AccountResponse frozen = accountService.freezeAccount(52L);
        assertThat(frozen.status()).isEqualTo(AccountStatus.FROZEN);

        AccountResponse unfrozen = accountService.unfreezeAccount(52L);
        assertThat(unfrozen.status()).isEqualTo(AccountStatus.ACTIVE);

        AccountResponse limitUpdated = accountService.updateDailyLimit(
                52L, new UpdateDailyLimitRequest(new BigDecimal("100000.25")));
        assertThat(limitUpdated.dailyLimit()).isEqualByComparingTo("100000.2500");

        AccountResponse closed = accountService.closeAccount(52L, adminPrincipal);
        assertThat(closed.status()).isEqualTo(AccountStatus.CLOSED);

        assertThatThrownBy(() -> accountService.freezeAccount(52L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Closed account");

        verify(accountRepository, times(5)).findLockedById(52L);
    }
}