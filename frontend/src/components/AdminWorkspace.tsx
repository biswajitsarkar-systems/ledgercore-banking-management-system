import { useCallback, useEffect, useMemo, useState } from "react";
import type { FormEvent } from "react";
import { ApiError, api } from "../api/httpClient";
import type {
    Account,
    AccountStatus,
    PagedLedgerEntries,
    ReconciliationReport,
} from "../types/api";
import { formatDateTime, formatInr } from "../utils/format";

type StatusFilter = "ALL" | AccountStatus;
const LEDGER_PAGE_SIZE = 10;

export function AdminWorkspace() {
    // Accounts state
    const [statusFilter, setStatusFilter] = useState<StatusFilter>("ALL");
    const [accounts, setAccounts] = useState<Account[]>([]);
    const [loadingAccounts, setLoadingAccounts] = useState(true);

    // Reconciliation audit state
    const [auditReport, setAuditReport] = useState<ReconciliationReport | null>(null);
    const [loadingAudit, setLoadingAudit] = useState(true);

    // Shared feedback banners
    const [bannerError, setBannerError] = useState<string | null>(null);
    const [bannerSuccess, setBannerSuccess] = useState<string | null>(null);

    // Cash Deposit form state
    const [depositAccountId, setDepositAccountId] = useState("");
    const [depositAmount, setDepositAmount] = useState("");
    const [depositDescription, setDepositDescription] = useState("");
    const [submittingDeposit, setSubmittingDeposit] = useState(false);

    // Transaction Reversal form state
    const [reverseTxId, setReverseTxId] = useState("");
    const [reverseReason, setReverseReason] = useState("");
    const [submittingReversal, setSubmittingReversal] = useState(false);

    // Row-level account controls state
    const [busyAccountId, setBusyAccountId] = useState<number | null>(null);
    const [editingLimitId, setEditingLimitId] = useState<number | null>(null);
    const [editingLimitValue, setEditingLimitValue] = useState("");

    // Admin account ledger inspector state
    const [inspectedAccountId, setInspectedAccountId] = useState<number | null>(null);
    const [ledgerPage, setLedgerPage] = useState<PagedLedgerEntries | null>(null);
    const [ledgerPageNum, setLedgerPageNum] = useState(0);
    const [loadingLedger, setLoadingLedger] = useState(false);

    const activeAccounts = useMemo(
        () => accounts.filter((acc) => acc.status === "ACTIVE"),
        [accounts]
    );

    const inspectedAccount = useMemo(
        () => accounts.find((acc) => acc.id === inspectedAccountId) ?? null,
        [accounts, inspectedAccountId]
    );

    const loadAccounts = useCallback(async (filter: StatusFilter) => {
        setLoadingAccounts(true);
        try {
            const list = await api.admin.listAccounts(filter === "ALL" ? undefined : filter);
            setAccounts(list);
        } catch (err) {
            setBannerError(err instanceof ApiError ? err.message : "Failed to load customer accounts.");
        } finally {
            setLoadingAccounts(false);
        }
    }, []);

    const loadReconciliation = useCallback(async () => {
        setLoadingAudit(true);
        try {
            const report = await api.admin.reconcileLedger();
            setAuditReport(report);
        } catch (err) {
            setBannerError(err instanceof ApiError ? err.message : "Failed to run ledger reconciliation.");
        } finally {
            setLoadingAudit(false);
        }
    }, []);

    const loadInspectedLedger = useCallback(async (accountId: number, page: number) => {
        setLoadingLedger(true);
        try {
            const data = await api.accounts.ledgerEntries(accountId, page, LEDGER_PAGE_SIZE);
            setLedgerPage(data);
        } catch (err) {
            setBannerError(err instanceof ApiError ? err.message : "Failed to load account ledger.");
        } finally {
            setLoadingLedger(false);
        }
    }, []);

    useEffect(() => {
        void loadAccounts(statusFilter);
    }, [statusFilter, loadAccounts]);

    useEffect(() => {
        void loadReconciliation();
    }, [loadReconciliation]);

    useEffect(() => {
        if (inspectedAccountId !== null) {
            void loadInspectedLedger(inspectedAccountId, ledgerPageNum);
        } else {
            setLedgerPage(null);
        }
    }, [inspectedAccountId, ledgerPageNum, loadInspectedLedger]);

    function clearBanners() {
        setBannerError(null);
        setBannerSuccess(null);
    }

    async function handleDepositSubmit(event: FormEvent<HTMLFormElement>) {
        event.preventDefault();
        clearBanners();

        const targetId = Number(depositAccountId);
        const amount = Number(depositAmount);

        if (!Number.isInteger(targetId) || targetId <= 0) {
            setBannerError("Enter a valid numeric target Account ID.");
            return;
        }
        if (!Number.isFinite(amount) || amount <= 0) {
            setBannerError("Deposit amount must be greater than 0 INR.");
            return;
        }

        setSubmittingDeposit(true);
        try {
            const res = await api.ledger.deposit({
                accountId: targetId,
                amount,
                description: depositDescription.trim() || undefined,
            });
            setBannerSuccess(
                `Cash deposit ${res.data.referenceId} completed: credited ${formatInr(amount)} to Account #${targetId}.`
            );
            setDepositAmount("");
            setDepositDescription("");
            await Promise.all([loadAccounts(statusFilter), loadReconciliation()]);
            if (inspectedAccountId === targetId) {
                setLedgerPageNum(0);
                await loadInspectedLedger(targetId, 0);
            }
        } catch (err) {
            if (err instanceof ApiError) {
                const firstField = Object.values(err.fieldErrors)[0];
                setBannerError(firstField ? `${err.message} (${firstField})` : err.message);
            } else {
                setBannerError("Deposit request failed.");
            }
        } finally {
            setSubmittingDeposit(false);
        }
    }

    async function handleReversalSubmit(event: FormEvent<HTMLFormElement>) {
        event.preventDefault();
        clearBanners();

        const txId = Number(reverseTxId);
        const reason = reverseReason.trim();

        if (!Number.isInteger(txId) || txId <= 0) {
            setBannerError("Enter a valid numeric Transaction ID to reverse.");
            return;
        }
        if (!reason) {
            setBannerError("Reversal reason is required.");
            return;
        }

        setSubmittingReversal(true);
        try {
            const res = await api.admin.reverseTransaction(txId, { reason });
            setBannerSuccess(
                `Reversal ${res.data.referenceId} posted for Transaction #${txId}. Compensating entries balanced.`
            );
            setReverseTxId("");
            setReverseReason("");
            await Promise.all([loadAccounts(statusFilter), loadReconciliation()]);
            if (inspectedAccountId !== null) {
                setLedgerPageNum(0);
                await loadInspectedLedger(inspectedAccountId, 0);
            }
        } catch (err) {
            if (err instanceof ApiError) {
                const firstField = Object.values(err.fieldErrors)[0];
                setBannerError(firstField ? `${err.message} (${firstField})` : err.message);
            } else {
                setBannerError("Reversal request failed.");
            }
        } finally {
            setSubmittingReversal(false);
        }
    }

    async function handleFreezeToggle(account: Account) {
        clearBanners();
        setBusyAccountId(account.id);
        try {
            const updated =
                account.status === "ACTIVE"
                    ? await api.admin.freezeAccount(account.id)
                    : await api.admin.unfreezeAccount(account.id);
            setBannerSuccess(
                `Account ${updated.accountNumber} (#${updated.id}) status updated to ${updated.status}.`
            );
            await loadAccounts(statusFilter);
        } catch (err) {
            setBannerError(err instanceof ApiError ? err.message : "Failed to update account status.");
        } finally {
            setBusyAccountId(null);
        }
    }

    function startEditingLimit(account: Account) {
        setEditingLimitId(account.id);
        setEditingLimitValue(String(account.dailyLimit));
    }

    async function handleSaveDailyLimit(accountId: number) {
        clearBanners();
        const parsedLimit = Number(editingLimitValue);
        if (!Number.isFinite(parsedLimit) || parsedLimit < 0) {
            setBannerError("Daily limit must be 0 or greater.");
            return;
        }

        setBusyAccountId(accountId);
        try {
            const updated = await api.admin.updateDailyLimit(accountId, parsedLimit);
            setBannerSuccess(
                `Daily limit for ${updated.accountNumber} updated to ${formatInr(updated.dailyLimit)}.`
            );
            setEditingLimitId(null);
            await loadAccounts(statusFilter);
        } catch (err) {
            setBannerError(err instanceof ApiError ? err.message : "Failed to update daily limit.");
        } finally {
            setBusyAccountId(null);
        }
    }

    function handleInspectAccount(accountId: number) {
        setInspectedAccountId(accountId);
        setLedgerPageNum(0);
    }

    function handlePrefillReversal(transactionId: number) {
        setReverseTxId(String(transactionId));
        setReverseReason("Admin reversal - customer dispute");
        window.scrollTo({ top: 0, behavior: "smooth" });
    }

    return (
        <div className="workspace-stack">
            {/* Live Reconciliation Audit Panel */}
            <section className="panel">
                <div className="panel-header">
                    <div>
                        <h3>Live Ledger Reconciliation Audit</h3>
                        <p className="muted">
                            Verifies global double-entry zero-sum and matches every stored account balance against its
                            append-only ledger journal
                        </p>
                    </div>
                    <button
                        type="button"
                        className="btn btn-primary btn-sm"
                        disabled={loadingAudit}
                        onClick={() => void loadReconciliation()}
                    >
                        {loadingAudit ? "Auditing..." : "Run Audit Now"}
                    </button>
                </div>

                {auditReport ? (
                    <>
                        <div
                            className={
                                auditReport.balanced
                                    ? "audit-banner audit-banner-ok"
                                    : "audit-banner audit-banner-fail"
                            }
                        >
                            <div>
                                <strong>
                                    {auditReport.balanced
                                        ? "LEDGER BALANCED — ZERO DISCREPANCIES"
                                        : `RECONCILIATION ALERT — ${auditReport.discrepancies.length} DISCREPANCY FOUND`}
                                </strong>
                                <div className="muted">
                                    Checked at {formatDateTime(auditReport.checkedAt)} ({auditReport.currency})
                                </div>
                            </div>
                            <span
                                className={auditReport.balanced ? "badge badge-active" : "badge badge-closed"}
                            >
                                {auditReport.balanced ? "BALANCED" : "UNBALANCED"}
                            </span>
                        </div>

                        <div className="kpi-grid" style={{ marginTop: 14 }}>
                            <div className="kpi-card">
                                <span className="muted">Global Ledger Net Sum</span>
                                <strong className="kpi-value mono">
                                    {formatInr(auditReport.globalLedgerSignedSum)}
                                </strong>
                                <span className="muted">
                                    Zero-Sum Check: {auditReport.globalLedgerZeroSum ? "PASS" : "FAIL"}
                                </span>
                            </div>

                            <div className="kpi-card">
                                <span className="muted">Global Accounts Balance Sum</span>
                                <strong className="kpi-value mono">
                                    {formatInr(auditReport.globalAccountsBalanceSum)}
                                </strong>
                                <span className="muted">
                                    Includes SYSTEM_CASH: {auditReport.globalAccountsZeroSum ? "PASS" : "FAIL"}
                                </span>
                            </div>

                            <div className="kpi-card">
                                <span className="muted">Audited Volume</span>
                                <strong className="kpi-value">
                                    {auditReport.totalTransactions} Tx / {auditReport.totalLedgerEntries} Entries
                                </strong>
                                <span className="muted">
                                    {auditReport.totalAccountsChecked} account(s) verified
                                </span>
                            </div>
                        </div>

                        {auditReport.discrepancies.length > 0 && (
                            <div className="table-wrap" style={{ marginTop: 16 }}>
                                <table className="data-table">
                                    <thead>
                                        <tr>
                                            <th>Account</th>
                                            <th>Type</th>
                                            <th className="num-col">Stored Balance</th>
                                            <th className="num-col">Ledger Sum</th>
                                            <th className="num-col">Discrepancy</th>
                                        </tr>
                                    </thead>
                                    <tbody>
                                        {auditReport.discrepancies.map((item) => (
                                            <tr key={item.accountId}>
                                                <td className="mono">
                                                    #{item.accountId} ({item.accountNumber})
                                                </td>
                                                <td>{item.accountType}</td>
                                                <td className="num-col mono">{formatInr(item.storedBalance)}</td>
                                                <td className="num-col mono">{formatInr(item.ledgerComputedBalance)}</td>
                                                <td className="num-col mono amount-debit">
                                                    {formatInr(item.discrepancy)}
                                                </td>
                                            </tr>
                                        ))}
                                    </tbody>
                                </table>
                            </div>
                        )}
                    </>
                ) : (
                    <p className="muted">Running initial ledger audit...</p>
                )}
            </section>

            {bannerError && (
                <div className="alert alert-error" role="alert">
                    {bannerError}
                </div>
            )}
            {bannerSuccess && (
                <div className="alert alert-success" role="status">
                    {bannerSuccess}
                </div>
            )}

            {/* Admin Action Forms: Cash Deposit + Transaction Reversal */}
            <div className="workspace-two-col">
                {/* Cash Deposit */}
                <section className="panel">
                    <div className="panel-header">
                        <div>
                            <h3>Cash Deposit (SYSTEM_CASH)</h3>
                            <p className="muted">
                                Debits SYSTEM_CASH vault and credits the target customer account atomically
                            </p>
                        </div>
                    </div>

                    <form className="form-stack" onSubmit={handleDepositSubmit}>
                        <label className="field">
                            <span>Target Account ID</span>
                            <input
                                type="number"
                                min="1"
                                step="1"
                                required
                                value={depositAccountId}
                                onChange={(e) => setDepositAccountId(e.target.value)}
                                placeholder="Enter customer Account ID (e.g. 5)"
                            />
                        </label>

                        {activeAccounts.length > 0 && (
                            <div className="chip-row">
                                <span className="muted">Quick select active:</span>
                                {activeAccounts.slice(0, 6).map((acc) => (
                                    <button
                                        key={acc.id}
                                        type="button"
                                        className="chip-btn"
                                        onClick={() => setDepositAccountId(String(acc.id))}
                                    >
                                        #{acc.id} ({acc.type})
                                    </button>
                                ))}
                            </div>
                        )}

                        <label className="field">
                            <span>Amount (INR)</span>
                            <input
                                type="number"
                                min="0.0001"
                                step="any"
                                required
                                onWheel={(e) => e.currentTarget.blur()}
                                value={depositAmount}
                                onChange={(e) => setDepositAmount(e.target.value)}
                                placeholder="5000.00"
                            />
                        </label>

                        <label className="field">
                            <span>Description (Optional)</span>
                            <input
                                type="text"
                                maxLength={255}
                                value={depositDescription}
                                onChange={(e) => setDepositDescription(e.target.value)}
                                placeholder="Branch cash deposit"
                            />
                        </label>

                        <button type="submit" className="btn btn-primary" disabled={submittingDeposit}>
                            {submittingDeposit ? "Posting Deposit..." : "Post Cash Deposit"}
                        </button>
                    </form>
                </section>

                {/* Transaction Reversal */}
                <section className="panel">
                    <div className="panel-header">
                        <div>
                            <h3>Reverse Transaction</h3>
                            <p className="muted">
                                Posts immutable compensating entries; database UNIQUE constraint blocks double reversals
                            </p>
                        </div>
                    </div>

                    <form className="form-stack" onSubmit={handleReversalSubmit}>
                        <label className="field">
                            <span>Original Transaction ID</span>
                            <input
                                type="number"
                                min="1"
                                step="1"
                                required
                                value={reverseTxId}
                                onChange={(e) => setReverseTxId(e.target.value)}
                                placeholder="Enter Transaction ID (or click Reverse in ledger below)"
                            />
                        </label>

                        <label className="field">
                            <span>Audit Reason</span>
                            <input
                                type="text"
                                required
                                maxLength={255}
                                value={reverseReason}
                                onChange={(e) => setReverseReason(e.target.value)}
                                placeholder="Customer dispute / duplicate charge"
                            />
                        </label>

                        <button type="submit" className="btn btn-danger" disabled={submittingReversal}>
                            {submittingReversal ? "Reversing..." : "Execute Compensating Reversal"}
                        </button>
                    </form>
                </section>
            </div>

            {/* All Customer Accounts Table */}
            <section className="panel">
                <div className="panel-header">
                    <div>
                        <h3>Customer Accounts Directory</h3>
                        <p className="muted">Freeze/unfreeze accounts, adjust daily limits, or inspect any ledger</p>
                    </div>

                    <div className="filter-bar">
                        {(["ALL", "ACTIVE", "FROZEN", "CLOSED"] as StatusFilter[]).map((status) => (
                            <button
                                key={status}
                                type="button"
                                className={statusFilter === status ? "chip-btn chip-active" : "chip-btn"}
                                onClick={() => setStatusFilter(status)}
                            >
                                {status}
                            </button>
                        ))}
                        <button
                            type="button"
                            className="btn btn-ghost btn-sm"
                            disabled={loadingAccounts}
                            onClick={() => void loadAccounts(statusFilter)}
                        >
                            Refresh
                        </button>
                    </div>
                </div>

                {loadingAccounts ? (
                    <p className="muted">Loading customer accounts...</p>
                ) : accounts.length === 0 ? (
                    <div className="empty-box">
                        <p className="muted">No customer accounts match filter &ldquo;{statusFilter}&rdquo;.</p>
                    </div>
                ) : (
                    <div className="table-wrap">
                        <table className="data-table">
                            <thead>
                                <tr>
                                    <th>ID</th>
                                    <th>Account Number</th>
                                    <th>Owner</th>
                                    <th>Type</th>
                                    <th>Status</th>
                                    <th className="num-col">Balance</th>
                                    <th className="num-col">Daily Limit</th>
                                    <th>Admin Controls</th>
                                </tr>
                            </thead>
                            <tbody>
                                {accounts.map((acc) => {
                                    const isBusy = busyAccountId === acc.id;
                                    const isEditing = editingLimitId === acc.id;
                                    const badgeClass =
                                        acc.status === "ACTIVE"
                                            ? "badge badge-active"
                                            : acc.status === "FROZEN"
                                                ? "badge badge-frozen"
                                                : "badge badge-closed";

                                    return (
                                        <tr key={acc.id}>
                                            <td className="mono">#{acc.id}</td>
                                            <td className="mono nowrap">{acc.accountNumber}</td>
                                            <td className="mono">User #{acc.ownerUserId}</td>
                                            <td>{acc.type}</td>
                                            <td>
                                                <span className={badgeClass}>{acc.status}</span>
                                            </td>
                                            <td className="num-col mono">{formatInr(acc.balance)}</td>
                                            <td className="num-col mono">
                                                {isEditing ? (
                                                    <div className="limit-inline-form">
                                                        <input
                                                            type="number"
                                                            min="0"
                                                            step="any"
                                                            value={editingLimitValue}
                                                            onChange={(e) => setEditingLimitValue(e.target.value)}
                                                            aria-label={`Daily limit for account ${acc.id}`}
                                                        />
                                                        <button
                                                            type="button"
                                                            className="btn btn-primary btn-xs"
                                                            disabled={isBusy}
                                                            onClick={() => void handleSaveDailyLimit(acc.id)}
                                                        >
                                                            Save
                                                        </button>
                                                        <button
                                                            type="button"
                                                            className="btn btn-ghost btn-xs"
                                                            disabled={isBusy}
                                                            onClick={() => setEditingLimitId(null)}
                                                        >
                                                            Cancel
                                                        </button>
                                                    </div>
                                                ) : (
                                                    formatInr(acc.dailyLimit)
                                                )}
                                            </td>
                                            <td>
                                                <div className="inline-actions">
                                                    {acc.status === "ACTIVE" && (
                                                        <button
                                                            type="button"
                                                            className="btn btn-warn btn-xs"
                                                            disabled={isBusy}
                                                            onClick={() => void handleFreezeToggle(acc)}
                                                        >
                                                            Freeze
                                                        </button>
                                                    )}
                                                    {acc.status === "FROZEN" && (
                                                        <button
                                                            type="button"
                                                            className="btn btn-success btn-xs"
                                                            disabled={isBusy}
                                                            onClick={() => void handleFreezeToggle(acc)}
                                                        >
                                                            Unfreeze
                                                        </button>
                                                    )}
                                                    {acc.status !== "CLOSED" && !isEditing && (
                                                        <button
                                                            type="button"
                                                            className="btn btn-ghost btn-xs"
                                                            disabled={isBusy}
                                                            onClick={() => startEditingLimit(acc)}
                                                        >
                                                            Edit Limit
                                                        </button>
                                                    )}
                                                    <button
                                                        type="button"
                                                        className="btn btn-ghost btn-xs"
                                                        onClick={() => handleInspectAccount(acc.id)}
                                                    >
                                                        Ledger
                                                    </button>
                                                </div>
                                            </td>
                                        </tr>
                                    );
                                })}
                            </tbody>
                        </table>
                    </div>
                )}
            </section>

            {/* Inspected Account Ledger Table */}
            {inspectedAccountId !== null && (
                <section className="panel">
                    <div className="panel-header">
                        <div>
                            <h3>
                                Admin Ledger Inspector{" "}
                                <span className="muted mono">
                                    (Account #{inspectedAccountId}
                                    {inspectedAccount ? ` — ${inspectedAccount.accountNumber}` : ""})
                                </span>
                            </h3>
                            <p className="muted">
                                Click &ldquo;Reverse&rdquo; on any non-reversal transaction to pre-fill the Reversal form above
                            </p>
                        </div>
                        <button
                            type="button"
                            className="btn btn-ghost btn-sm"
                            onClick={() => setInspectedAccountId(null)}
                        >
                            Close Inspector
                        </button>
                    </div>

                    {loadingLedger ? (
                        <p className="muted">Loading ledger entries...</p>
                    ) : !ledgerPage || ledgerPage.content.length === 0 ? (
                        <div className="empty-box">
                            <p className="muted">No ledger entries found for Account #{inspectedAccountId}.</p>
                        </div>
                    ) : (
                        <>
                            <div className="table-wrap">
                                <table className="data-table">
                                    <thead>
                                        <tr>
                                            <th>Timestamp</th>
                                            <th>Tx ID</th>
                                            <th>Reference</th>
                                            <th>Type</th>
                                            <th>Direction</th>
                                            <th className="num-col">Amount (INR)</th>
                                            <th>Description</th>
                                            <th>Action</th>
                                        </tr>
                                    </thead>
                                    <tbody>
                                        {ledgerPage.content.map((entry) => (
                                            <tr key={entry.entryId}>
                                                <td className="nowrap">{formatDateTime(entry.createdAt)}</td>
                                                <td className="mono">#{entry.transactionId}</td>
                                                <td className="mono">{entry.referenceId}</td>
                                                <td>
                                                    <span className="badge badge-neutral">{entry.transactionType}</span>
                                                </td>
                                                <td>
                                                    <span
                                                        className={
                                                            entry.direction === "CREDIT"
                                                                ? "badge badge-credit"
                                                                : "badge badge-debit"
                                                        }
                                                    >
                                                        {entry.direction}
                                                    </span>
                                                </td>
                                                <td
                                                    className={
                                                        entry.direction === "CREDIT"
                                                            ? "num-col mono amount-credit"
                                                            : "num-col mono amount-debit"
                                                    }
                                                >
                                                    {entry.direction === "CREDIT" ? "+" : "-"}
                                                    {formatInr(entry.amount)}
                                                </td>
                                                <td>{entry.description || "—"}</td>
                                                <td>
                                                    {entry.transactionType !== "REVERSAL" ? (
                                                        <button
                                                            type="button"
                                                            className="btn btn-danger btn-xs"
                                                            onClick={() => handlePrefillReversal(entry.transactionId)}
                                                        >
                                                            Reverse
                                                        </button>
                                                    ) : (
                                                        <span className="muted">—</span>
                                                    )}
                                                </td>
                                            </tr>
                                        ))}
                                    </tbody>
                                </table>
                            </div>

                            <div className="pagination-bar">
                                <span className="muted">
                                    Page {ledgerPage.page + 1} of {Math.max(ledgerPage.totalPages, 1)} (
                                    {ledgerPage.totalElements} total entries)
                                </span>
                                <div className="inline-actions">
                                    <button
                                        type="button"
                                        className="btn btn-ghost btn-sm"
                                        disabled={ledgerPage.page <= 0 || loadingLedger}
                                        onClick={() => setLedgerPageNum((prev) => Math.max(prev - 1, 0))}
                                    >
                                        Previous
                                    </button>
                                    <button
                                        type="button"
                                        className="btn btn-ghost btn-sm"
                                        disabled={ledgerPage.last || loadingLedger}
                                        onClick={() => setLedgerPageNum((prev) => prev + 1)}
                                    >
                                        Next
                                    </button>
                                </div>
                            </div>
                        </>
                    )}
                </section>
            )}
        </div>
    );
}