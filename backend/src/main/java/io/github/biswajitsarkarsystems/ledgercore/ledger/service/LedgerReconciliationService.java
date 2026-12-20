package io.github.biswajitsarkarsystems.ledgercore.ledger.service;

import io.github.biswajitsarkarsystems.ledgercore.account.domain.Account;
import io.github.biswajitsarkarsystems.ledgercore.account.repository.AccountRepository;
import io.github.biswajitsarkarsystems.ledgercore.ledger.domain.EntryDirection;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.AccountDiscrepancy;
import io.github.biswajitsarkarsystems.ledgercore.ledger.dto.LedgerDtos.ReconciliationReportResponse;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.LedgerEntryRepository;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.LedgerEntryRepository.AccountLedgerSum;
import io.github.biswajitsarkarsystems.ledgercore.ledger.repository.LedgerTransactionRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LedgerReconciliationService {

    private final AccountRepository accountRepository;
    private final LedgerTransactionRepository transactionRepository;
    private final LedgerEntryRepository entryRepository;
    private final Clock clock;

    @Autowired
    public LedgerReconciliationService(
            AccountRepository accountRepository,
            LedgerTransactionRepository transactionRepository,
            LedgerEntryRepository entryRepository) {
        this(accountRepository, transactionRepository, entryRepository, Clock.systemUTC());
    }

    LedgerReconciliationService(
            AccountRepository accountRepository,
            LedgerTransactionRepository transactionRepository,
            LedgerEntryRepository entryRepository,
            Clock clock) {
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
        this.entryRepository = entryRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ReconciliationReportResponse reconcile() {
        List<Account> allAccounts = accountRepository.findAll(Sort.by(Sort.Direction.ASC, "id"));
        BigDecimal globalLedgerSignedSum = normalize(
                entryRepository.calculateGlobalSignedBalance(EntryDirection.CREDIT));
        List<AccountLedgerSum> perAccountSums =
                entryRepository.calculateAllAccountSignedBalances(EntryDirection.CREDIT);

        Map<Long, BigDecimal> ledgerNetByAccountId = new HashMap<>(perAccountSums.size());
        for (AccountLedgerSum row : perAccountSums) {
            ledgerNetByAccountId.put(row.getAccountId(), normalize(row.getNetBalance()));
        }

        BigDecimal globalAccountsBalanceSum = Account.ZERO_INR;
        List<AccountDiscrepancy> discrepancies = new ArrayList<>();

        for (Account account : allAccounts) {
            BigDecimal storedBalance = normalize(account.getBalance());
            BigDecimal ledgerComputedBalance = ledgerNetByAccountId.getOrDefault(account.getId(), Account.ZERO_INR);
            globalAccountsBalanceSum = globalAccountsBalanceSum.add(storedBalance);

            BigDecimal diff = storedBalance.subtract(ledgerComputedBalance)
                    .setScale(Account.MONEY_SCALE, RoundingMode.HALF_EVEN);
            if (diff.compareTo(BigDecimal.ZERO) != 0) {
                discrepancies.add(new AccountDiscrepancy(
                        account.getId(),
                        account.getAccountNumber(),
                        account.getType(),
                        storedBalance,
                        ledgerComputedBalance,
                        diff));
            }
        }

        globalAccountsBalanceSum = normalize(globalAccountsBalanceSum);
        boolean globalLedgerZeroSum = globalLedgerSignedSum.compareTo(BigDecimal.ZERO) == 0;
        boolean globalAccountsZeroSum = globalAccountsBalanceSum.compareTo(BigDecimal.ZERO) == 0;
        boolean balanced = globalLedgerZeroSum && globalAccountsZeroSum && discrepancies.isEmpty();

        return new ReconciliationReportResponse(
                balanced,
                clock.instant(),
                Account.CURRENCY_INR,
                allAccounts.size(),
                transactionRepository.count(),
                entryRepository.count(),
                globalLedgerSignedSum,
                globalAccountsBalanceSum,
                globalLedgerZeroSum,
                globalAccountsZeroSum,
                discrepancies);
    }

    private BigDecimal normalize(BigDecimal value) {
        if (value == null) {
            return Account.ZERO_INR;
        }
        return value.setScale(Account.MONEY_SCALE, RoundingMode.HALF_EVEN);
    }
}