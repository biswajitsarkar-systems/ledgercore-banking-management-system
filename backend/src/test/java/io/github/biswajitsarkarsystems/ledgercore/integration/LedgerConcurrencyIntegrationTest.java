package io.github.biswajitsarkarsystems.ledgercore.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.biswajitsarkarsystems.ledgercore.account.domain.Account;
import io.github.biswajitsarkarsystems.ledgercore.account.domain.AccountType;
import io.github.biswajitsarkarsystems.ledgercore.account.dto.AccountDtos.AccountResponse;
import io.github.biswajitsarkarsystems.ledgercore.account.dto.AccountDtos.CreateAccountRequest;
import io.github.biswajitsarkarsystems.ledgercore.account.dto.AccountDtos.UpdateDailyLimitRequest;
import io.github.biswajitsarkarsystems.ledgercore.account.repository.AccountRepository;
import io.github.biswajitsarkarsystems.ledgercore.account.service.AccountService;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.BusinessRuleException;
import io.github.biswajitsarkarsystems.ledgercore.common.exception.ConflictException;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.DepositRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.ReconciliationReportResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.ReversalRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.TransactionResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.TransferRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.WithdrawalRequest;
import io.github.biswajitsarkarsystems.ledgercore.ledger.service.IdempotencyService.IdempotentResult;
import io.github.biswajitsarkarsystems.ledgercore.ledger.service.LedgerOperationFacade;
import io.github.biswajitsarkarsystems.ledgercore.ledger.service.LedgerReconciliationService;
import io.github.biswajitsarkarsystems.ledgercore.security.AuthenticatedUser;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.User;
import io.github.biswajitsarkarsystems.ledgercore.user.domain.UserRole;
import io.github.biswajitsarkarsystems.ledgercore.user.repository.UserRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
class LedgerConcurrencyIntegrationTest extends AbstractMySqlIntegrationTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private AccountService accountService;

    @Autowired
    private LedgerOperationFacade ledgerOperationFacade;

    @Autowired
    private LedgerReconciliationService ledgerReconciliationService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void oppositeDirectionConcurrentTransfersHaveZeroDeadlocksAndPreserveExactBalances() throws Exception {
        AuthenticatedUser admin = createUser(UserRole.ADMIN);
        AuthenticatedUser customerA = createUser(UserRole.CUSTOMER);
        AuthenticatedUser customerB = createUser(UserRole.CUSTOMER);

        AccountResponse accA = accountService.createAccount(
                customerA.id(), new CreateAccountRequest(AccountType.CHECKING));
        AccountResponse accB = accountService.createAccount(
                customerB.id(), new CreateAccountRequest(AccountType.SAVINGS));

        ledgerOperationFacade.deposit(
                admin,
                new DepositRequest(accA.id(), new BigDecimal("10000.0000"), "Seed A"),
                newKey("seed-a"));
        ledgerOperationFacade.deposit(
                admin,
                new DepositRequest(accB.id(), new BigDecimal("10000.0000"), "Seed B"),
                newKey("seed-b"));

        int transfersPerDirection = 50;
        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < transfersPerDirection; i++) {
            final int idx = i;
            tasks.add(() -> {
                ledgerOperationFacade.transfer(
                        customerA,
                        new TransferRequest(accA.id(), accB.id(), new BigDecimal("10.0000"), "A->B #" + idx),
                        newKey("a-to-b-" + idx));
                return null;
            });
            tasks.add(() -> {
                ledgerOperationFacade.transfer(
                        customerB,
                        new TransferRequest(accB.id(), accA.id(), new BigDecimal("7.5000"), "B->A #" + idx),
                        newKey("b-to-a-" + idx));
                return null;
            });
        }

        List<Throwable> errors = runConcurrently(tasks);
        assertThat(errors).isEmpty();

        // Net change: A = 10000 - (50 * 10) + (50 * 7.5) = 9875.0000; B = 10000 + 500 - 375 = 10125.0000
        assertThat(balanceOf(accA.id())).isEqualByComparingTo("9875.0000");
        assertThat(balanceOf(accB.id())).isEqualByComparingTo("10125.0000");
        assertGlobalLedgerBalanced();
    }

    @Test
    void concurrentWithdrawalsPreventOverdraftAndPreserveNonNegativeBalance() throws Exception {
        AuthenticatedUser admin = createUser(UserRole.ADMIN);
        AuthenticatedUser customer = createUser(UserRole.CUSTOMER);

        AccountResponse acc = accountService.createAccount(
                customer.id(), new CreateAccountRequest(AccountType.CHECKING));

        ledgerOperationFacade.deposit(
                admin,
                new DepositRequest(acc.id(), new BigDecimal("1000.0000"), "Seed overdraft test"),
                newKey("seed-od"));

        AtomicInteger successes = new AtomicInteger();
        AtomicInteger businessRejections = new AtomicInteger();
        List<Callable<Void>> tasks = new ArrayList<>();

        for (int i = 0; i < 10; i++) {
            final int idx = i;
            tasks.add(() -> {
                try {
                    ledgerOperationFacade.withdraw(
                            customer,
                            new WithdrawalRequest(acc.id(), new BigDecimal("300.0000"), "ATM #" + idx),
                            newKey("wdr-od-" + idx));
                    successes.incrementAndGet();
                } catch (BusinessRuleException ex) {
                    assertThat(ex.getMessage()).contains("Insufficient");
                    businessRejections.incrementAndGet();
                }
                return null;
            });
        }

        List<Throwable> unexpectedErrors = runConcurrently(tasks);
        assertThat(unexpectedErrors).isEmpty();
        assertThat(successes.get()).isEqualTo(3);
        assertThat(businessRejections.get()).isEqualTo(7);
        assertThat(balanceOf(acc.id())).isEqualByComparingTo("100.0000");
        assertGlobalLedgerBalanced();
    }

    @Test
    void concurrentOutboundTransfersEnforceDailyLimitAtomically() throws Exception {
        AuthenticatedUser admin = createUser(UserRole.ADMIN);
        AuthenticatedUser sender = createUser(UserRole.CUSTOMER);
        AuthenticatedUser receiver = createUser(UserRole.CUSTOMER);

        AccountResponse sourceAcc = accountService.createAccount(
                sender.id(), new CreateAccountRequest(AccountType.CHECKING));
        accountService.updateDailyLimit(
                sourceAcc.id(), new UpdateDailyLimitRequest(new BigDecimal("2500.0000")));

        AccountResponse destAcc = accountService.createAccount(
                receiver.id(), new CreateAccountRequest(AccountType.SAVINGS));

        ledgerOperationFacade.deposit(
                admin,
                new DepositRequest(sourceAcc.id(), new BigDecimal("10000.0000"), "Seed limit test"),
                newKey("seed-lim"));

        AtomicInteger successes = new AtomicInteger();
        AtomicInteger limitRejections = new AtomicInteger();
        List<Callable<Void>> tasks = new ArrayList<>();

        for (int i = 0; i < 6; i++) {
            final int idx = i;
            tasks.add(() -> {
                try {
                    ledgerOperationFacade.transfer(
                            sender,
                            new TransferRequest(
                                    sourceAcc.id(), destAcc.id(), new BigDecimal("1000.0000"), "Limit #" + idx),
                            newKey("trf-lim-" + idx));
                    successes.incrementAndGet();
                } catch (BusinessRuleException ex) {
                    assertThat(ex.getMessage()).contains("Daily outbound limit exceeded");
                    limitRejections.incrementAndGet();
                }
                return null;
            });
        }

        List<Throwable> unexpectedErrors = runConcurrently(tasks);
        assertThat(unexpectedErrors).isEmpty();
        assertThat(successes.get()).isEqualTo(2);
        assertThat(limitRejections.get()).isEqualTo(4);
        assertThat(balanceOf(sourceAcc.id())).isEqualByComparingTo("8000.0000");
        assertThat(balanceOf(destAcc.id())).isEqualByComparingTo("2000.0000");
        assertGlobalLedgerBalanced();
    }

    @Test
    void concurrentIdempotentDepositsCommitOnceAndRecoverCommittedResponse() throws Exception {
        AuthenticatedUser admin = createUser(UserRole.ADMIN);
        AuthenticatedUser customer = createUser(UserRole.CUSTOMER);

        AccountResponse acc = accountService.createAccount(
                customer.id(), new CreateAccountRequest(AccountType.SAVINGS));

        String sharedKey = newKey("shared-dep");
        DepositRequest request = new DepositRequest(acc.id(), new BigDecimal("1500.2500"), "Idempotent cash");

        AtomicInteger freshCommits = new AtomicInteger();
        AtomicInteger replayHits = new AtomicInteger();
        AtomicInteger raceConflicts = new AtomicInteger();
        Set<String> seenReferences = ConcurrentHashMap.newKeySet();

        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            tasks.add(() -> {
                try {
                    IdempotentResult<TransactionResponse> res =
                            ledgerOperationFacade.deposit(admin, request, sharedKey);
                    seenReferences.add(res.body().referenceId());
                    if (res.replayed()) {
                        replayHits.incrementAndGet();
                    } else {
                        freshCommits.incrementAndGet();
                    }
                } catch (ConflictException | DataIntegrityViolationException ex) {
                    raceConflicts.incrementAndGet();
                }
                return null;
            });
        }

        List<Throwable> unexpectedErrors = runConcurrently(tasks);
        assertThat(unexpectedErrors).isEmpty();
        assertThat(freshCommits.get()).isEqualTo(1);
        assertThat(freshCommits.get() + replayHits.get() + raceConflicts.get()).isEqualTo(10);
        assertThat(seenReferences).hasSize(1);
        assertThat(balanceOf(acc.id())).isEqualByComparingTo("1500.2500");

        IdempotentResult<TransactionResponse> retry = ledgerOperationFacade.deposit(admin, request, sharedKey);
        assertThat(retry.replayed()).isTrue();
        assertThat(seenReferences).containsExactly(retry.body().referenceId());
        assertThat(balanceOf(acc.id())).isEqualByComparingTo("1500.2500");
        assertGlobalLedgerBalanced();
    }

    @Test
    void concurrentAdminReversalsAllowExactlyOneReversalAndKeepLedgerBalanced() throws Exception {
        AuthenticatedUser admin = createUser(UserRole.ADMIN);
        AuthenticatedUser sender = createUser(UserRole.CUSTOMER);
        AuthenticatedUser receiver = createUser(UserRole.CUSTOMER);

        AccountResponse accA = accountService.createAccount(
                sender.id(), new CreateAccountRequest(AccountType.CHECKING));
        AccountResponse accB = accountService.createAccount(
                receiver.id(), new CreateAccountRequest(AccountType.SAVINGS));

        ledgerOperationFacade.deposit(
                admin,
                new DepositRequest(accA.id(), new BigDecimal("5000.0000"), "Seed rev"),
                newKey("seed-rev"));

        TransactionResponse transfer = ledgerOperationFacade.transfer(
                sender,
                new TransferRequest(accA.id(), accB.id(), new BigDecimal("1750.5000"), "Disputed transfer"),
                newKey("trf-rev")).body();

        AtomicInteger successes = new AtomicInteger();
        AtomicInteger conflictRejections = new AtomicInteger();
        List<Callable<Void>> tasks = new ArrayList<>();

        for (int i = 0; i < 6; i++) {
            final int idx = i;
            tasks.add(() -> {
                try {
                    ledgerOperationFacade.reverseTransaction(
                            transfer.id(),
                            admin,
                            new ReversalRequest("Concurrent dispute #" + idx),
                            newKey("rev-race-" + idx));
                    successes.incrementAndGet();
                } catch (ConflictException | DataIntegrityViolationException ex) {
                    conflictRejections.incrementAndGet();
                }
                return null;
            });
        }

        List<Throwable> unexpectedErrors = runConcurrently(tasks);
        assertThat(unexpectedErrors).isEmpty();
        assertThat(successes.get()).isEqualTo(1);
        assertThat(conflictRejections.get()).isEqualTo(5);
        assertThat(balanceOf(accA.id())).isEqualByComparingTo("5000.0000");
        assertThat(balanceOf(accB.id())).isEqualByComparingTo("0.0000");
        assertGlobalLedgerBalanced();
    }

    @Test
    void ledgerEntriesTriggersRejectDirectUpdateAndDeleteAtDatabaseLevel() {
        AuthenticatedUser admin = createUser(UserRole.ADMIN);
        AuthenticatedUser customer = createUser(UserRole.CUSTOMER);

        AccountResponse acc = accountService.createAccount(
                customer.id(), new CreateAccountRequest(AccountType.CHECKING));

        TransactionResponse deposit = ledgerOperationFacade.deposit(
                admin,
                new DepositRequest(acc.id(), new BigDecimal("500.0000"), "Immutability trigger check"),
                newKey("imm-dep")).body();

        Long entryId = deposit.entries().get(0).id();

        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE ledger_entries SET amount = 999.0000 WHERE id = ?", entryId))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");

        assertThatThrownBy(() -> jdbcTemplate.update(
                "DELETE FROM ledger_entries WHERE id = ?", entryId))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");
    }

    private AuthenticatedUser createUser(UserRole role) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        User saved = userRepository.save(new User(
                "u_" + suffix,
                "u_" + suffix + "@ledgercore.test",
                "{noop}test-hash",
                "Test User " + suffix,
                role,
                true));
        return new AuthenticatedUser(saved.getId(), saved.getUsername(), saved.getEmail(), saved.getRole());
    }

    private BigDecimal balanceOf(Long accountId) {
        return accountRepository.findById(accountId)
                .map(Account::getBalance)
                .orElseThrow();
    }

    private void assertGlobalLedgerBalanced() {
        ReconciliationReportResponse report = ledgerReconciliationService.reconcile();
        assertThat(report.balanced()).isTrue();
        assertThat(report.globalLedgerZeroSum()).isTrue();
        assertThat(report.globalAccountsZeroSum()).isTrue();
        assertThat(report.globalLedgerSignedSum()).isEqualByComparingTo("0.0000");
        assertThat(report.globalAccountsBalanceSum()).isEqualByComparingTo("0.0000");
        assertThat(report.discrepancies()).isEmpty();
    }

    private String newKey(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().replace("-", "");
    }

    private List<Throwable> runConcurrently(List<Callable<Void>> tasks) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Void>> futures = new ArrayList<>(tasks.size());

        try {
            for (Callable<Void> task : tasks) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(15, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timed out waiting for start barrier");
                    }
                    return task.call();
                }));
            }

            assertThat(ready.await(15, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<Throwable> errors = new ArrayList<>();
            for (Future<Void> future : futures) {
                try {
                    future.get(60, TimeUnit.SECONDS);
                } catch (Exception ex) {
                    errors.add(ex.getCause() != null ? ex.getCause() : ex);
                }
            }
            return errors;
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(10, TimeUnit.SECONDS);
        }
    }
}