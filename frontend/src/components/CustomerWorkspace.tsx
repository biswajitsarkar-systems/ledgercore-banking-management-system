import { useCallback, useEffect, useMemo, useState } from "react";
import type { FormEvent } from "react";
import { ApiError, api } from "../api/httpClient";
import type { Account, PagedLedgerEntries } from "../types/api";
import { formatDateTime, formatInr } from "../utils/format";

type MovementTab = "transfer" | "withdraw";
const PAGE_SIZE = 10;

export function CustomerWorkspace() {
    const [accounts, setAccounts] = useState<Account[]>([]);
    const [loadingAccounts, setLoadingAccounts] = useState(true);
    const [accountsError, setAccountsError] = useState<string | null>(null);
    const [selectedAccountId, setSelectedAccountId] = useState<number | null>(null);

    // Create account state
    const [showCreateForm, setShowCreateForm] = useState(false);
    const [newAccountType, setNewAccountType] = useState<"CHECKING" | "SAVINGS">("CHECKING");
    const [newDailyLimit, setNewDailyLimit] = useState("50000");
    const [creatingAccount, setCreatingAccount] = useState(false);
    const [closingAccountId, setClosingAccountId] = useState<number | null>(null);

    // Money movement state
    const [movementTab, setMovementTab] = useState<MovementTab>("transfer");
    const [sourceAccountId, setSourceAccountId] = useState<string>("");
    const [destinationAccountId, setDestinationAccountId] = useState<string>("");
    const [withdrawAccountId, setWithdrawAccountId] = useState<string>("");
    const [amountInput, setAmountInput] = useState<string>("");
    const [descriptionInput, setDescriptionInput] = useState<string>("");
    const [submittingMove, setSubmittingMove] = useState(false);

    // Shared workspace feedback banners
    const [bannerError, setBannerError] = useState<string | null>(null);
    const [bannerSuccess, setBannerSuccess] = useState<string | null>(null);

    // Paginated ledger state
    const [ledgerPage, setLedgerPage] = useState<PagedLedgerEntries | null>(null);
    const [pageNumber, setPageNumber] = useState(0);
    const [loadingLedger, setLoadingLedger] = useState(false);
    const [ledgerError, setLedgerError] = useState<string | null>(null);

    const activeAccounts = useMemo(
        () => accounts.filter((acc) => acc.status === "ACTIVE"),
        [accounts]
    );

    const selectedAccount = useMemo(
        () => accounts.find((acc) => acc.id === selectedAccountId) ?? null,
        [accounts, selectedAccountId]
    );

    const totalBalance = useMemo(
        () => accounts.reduce((sum, acc) => sum + Number(acc.balance), 0),
        [accounts]
    );

    const loadAccounts = useCallback(async (preferredAccountId?: number) => {
        setLoadingAccounts(true);
        setAccountsError(null);
        try {
            const list = await api.accounts.listMine();
            setAccounts(list);

            setSelectedAccountId((current) => {
                if (preferredAccountId && list.some((a) => a.id === preferredAccountId)) {
                    return preferredAccountId;
                }
                if (current && list.some((a) => a.id === current)) {
                    return current;
                }
                return list[0]?.id ?? null;
            });

            const firstActive = list.find((a) => a.status === "ACTIVE");
            setSourceAccountId((current) => {
                if (current && list.some((a) => String(a.id) === current && a.status === "ACTIVE")) {
                    return current;
                }
                return firstActive ? String(firstActive.id) : "";
            });
            setWithdrawAccountId((current) => {
                if (current && list.some((a) => String(a.id) === current && a.status === "ACTIVE")) {
                    return current;
                }
                return firstActive ? String(firstActive.id) : "";
            });
        } catch (err) {
            setAccountsError(err instanceof ApiError ? err.message : "Failed to load accounts.");
        } finally {
            setLoadingAccounts(false);
        }
    }, []);

    const loadLedger = useCallback(async (accountId: number, page: number) => {
        setLoadingLedger(true);
        setLedgerError(null);
        try {
            const data = await api.accounts.ledgerEntries(accountId, page, PAGE_SIZE);
            setLedgerPage(data);
        } catch (err) {
            setLedgerError(err instanceof ApiError ? err.message : "Failed to load ledger entries.");
        } finally {
            setLoadingLedger(false);
        }
    }, []);

    useEffect(() => {
        void loadAccounts();
    }, [loadAccounts]);

    useEffect(() => {
        if (selectedAccountId !== null) {
            void loadLedger(selectedAccountId, pageNumber);
        } else {
            setLedgerPage(null);
        }
    }, [selectedAccountId, pageNumber, loadLedger]);

    function handleSelectAccount(accountId: number) {
        setSelectedAccountId(accountId);
        setPageNumber(0);
    }

    async function handleCreateAccount(event: FormEvent<HTMLFormElement>) {
        event.preventDefault();
        setBannerError(null);
        setBannerSuccess(null);

        const parsedLimit = newDailyLimit.trim() === "" ? undefined : Number(newDailyLimit);
        if (parsedLimit !== undefined && (!Number.isFinite(parsedLimit) || parsedLimit < 0)) {
            setBannerError("Daily limit must be a non-negative number.");
            return;
        }

        setCreatingAccount(true);
        try {
            const created = await api.accounts.create({
                type: newAccountType,
                dailyLimit: parsedLimit,
            });
            setBannerSuccess(`Opened ${created.type} account ${created.accountNumber} (ID #${created.id}).`);
            setShowCreateForm(false);
            setNewDailyLimit("50000");
            setPageNumber(0);
            await loadAccounts(created.id);
        } catch (err) {
            setBannerError(err instanceof ApiError ? err.message : "Unable to create account.");
        } finally {
            setCreatingAccount(false);
        }
    }

    async function handleCloseAccount(account: Account) {
        setBannerError(null);
        setBannerSuccess(null);
        setClosingAccountId(account.id);
        try {
            const closed = await api.accounts.close(account.id);
            setBannerSuccess(`Account ${closed.accountNumber} is now CLOSED.`);
            await loadAccounts(closed.id);
        } catch (err) {
            setBannerError(err instanceof ApiError ? err.message : "Unable to close account.");
        } finally {
            setClosingAccountId(null);
        }
    }

    async function handleMovementSubmit(event: FormEvent<HTMLFormElement>) {
        event.preventDefault();
        setBannerError(null);
        setBannerSuccess(null);

        const amount = Number(amountInput);
        if (!Number.isFinite(amount) || amount <= 0) {
            setBannerError("Amount must be greater than 0 INR.");
            return;
        }

        const description = descriptionInput.trim() || undefined;
        setSubmittingMove(true);

        try {
            if (movementTab === "transfer") {
                const srcId = Number(sourceAccountId);
                const dstId = Number(destinationAccountId);
                if (!Number.isInteger(srcId) || srcId <= 0) {
                    setBannerError("Select a valid source account.");
                    return;
                }
                if (!Number.isInteger(dstId) || dstId <= 0) {
                    setBannerError("Enter a valid numeric destination account ID.");
                    return;
                }
                if (srcId === dstId) {
                    setBannerError("Source and destination accounts must be different.");
                    return;
                }

                const res = await api.ledger.transfer({
                    sourceAccountId: srcId,
                    destinationAccountId: dstId,
                    amount,
                    description,
                });

                setBannerSuccess(
                    `Transfer ${res.data.referenceId} completed (${formatInr(amount)} from #${srcId} to #${dstId}).`
                );
                setAmountInput("");
                setDescriptionInput("");
                setPageNumber(0);
                await loadAccounts(srcId);
                await loadLedger(srcId, 0);
            } else {
                const srcId = Number(withdrawAccountId);
                if (!Number.isInteger(srcId) || srcId <= 0) {
                    setBannerError("Select a valid account to withdraw from.");
                    return;
                }

                const res = await api.ledger.withdraw({
                    accountId: srcId,
                    amount,
                    description,
                });

                setBannerSuccess(
                    `Withdrawal ${res.data.referenceId} completed (${formatInr(amount)} from #${srcId}).`
                );
                setAmountInput("");
                setDescriptionInput("");
                setPageNumber(0);
                await loadAccounts(srcId);
                await loadLedger(srcId, 0);
            }
        } catch (err) {
            if (err instanceof ApiError) {
                const firstFieldError = Object.values(err.fieldErrors)[0];
                setBannerError(firstFieldError ? `${err.message} (${firstFieldError})` : err.message);
            } else {
                setBannerError("Transaction request failed.");
            }
        } finally {
            setSubmittingMove(false);
        }
    }

    const quickDestinationTargets = activeAccounts.filter(
        (acc) => String(acc.id) !== sourceAccountId
    );

    return (
        <div className="workspace-stack">
            {/* KPI Strip */}
            <section className="kpi-grid" aria-label="Account summary">
                <div className="kpi-card">
                    <span className="muted">Total Portfolio Balance</span>
                    <strong className="kpi-value">{formatInr(totalBalance)}</strong>
                    <span className="muted">{accounts.length} total account(s) in INR</span>
                </div>

                <div className="kpi-card">
                    <span className="muted">Active Accounts</span>
                    <strong className="kpi-value">{activeAccounts.length}</strong>
                    <span className="muted">Ready for transfers &amp; withdrawals</span>
                </div>

                <div className="kpi-card">
                    <span className="muted">Selected Account Daily Limit</span>
                    <strong className="kpi-value">
                        {selectedAccount ? formatInr(selectedAccount.dailyLimit) : "—"}
                    </strong>
                    <span className="muted mono">
                        {selectedAccount ? selectedAccount.accountNumber : "No account selected"}
                    </span>
                </div>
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

            {/* Accounts + Money Movement Split */}
            <div className="workspace-two-col">
                {/* Accounts Panel */}
                <section className="panel">
                    <div className="panel-header">
                        <div>
                            <h3>My Accounts</h3>
                            <p className="muted">Select any account to inspect its append-only ledger</p>
                        </div>
                        <div className="inline-actions">
                            <button
                                type="button"
                                className="btn btn-ghost btn-sm"
                                onClick={() => void loadAccounts()}
                                disabled={loadingAccounts}
                            >
                                Refresh
                            </button>
                            <button
                                type="button"
                                className="btn btn-primary btn-sm"
                                onClick={() => setShowCreateForm((prev) => !prev)}
                            >
                                {showCreateForm ? "Cancel" : "+ Open Account"}
                            </button>
                        </div>
                    </div>

                    {showCreateForm && (
                        <form className="subpanel form-stack" onSubmit={handleCreateAccount}>
                            <h4>Open New INR Account</h4>
                            <div className="form-row">
                                <label className="field">
                                    <span>Account Type</span>
                                    <select
                                        value={newAccountType}
                                        onChange={(e) => setNewAccountType(e.target.value as "CHECKING" | "SAVINGS")}
                                    >
                                        <option value="CHECKING">CHECKING</option>
                                        <option value="SAVINGS">SAVINGS</option>
                                    </select>
                                </label>

                                <label className="field">
                                    <span>Daily Outbound Limit (INR)</span>
                                    <input
                                        type="number"
                                        min="0"
                                        step="0.01"
                                        value={newDailyLimit}
                                        onChange={(e) => setNewDailyLimit(e.target.value)}
                                        placeholder="50000"
                                    />
                                </label>
                            </div>

                            <button type="submit" className="btn btn-primary" disabled={creatingAccount}>
                                {creatingAccount ? "Creating..." : "Create Account"}
                            </button>
                        </form>
                    )}

                    {accountsError && <div className="alert alert-error">{accountsError}</div>}

                    {loadingAccounts ? (
                        <p className="muted">Loading accounts...</p>
                    ) : accounts.length === 0 ? (
                        <div className="empty-box">
                            <p>You don&apos;t have any accounts yet.</p>
                            <p className="muted">Click &ldquo;+ Open Account&rdquo; to create a Checking or Savings account.</p>
                        </div>
                    ) : (
                        <div className="account-list">
                            {accounts.map((acc) => {
                                const isSelected = acc.id === selectedAccountId;
                                const badgeClass =
                                    acc.status === "ACTIVE"
                                        ? "badge badge-active"
                                        : acc.status === "FROZEN"
                                            ? "badge badge-frozen"
                                            : "badge badge-closed";
                                const canClose = acc.status === "ACTIVE" && Number(acc.balance) === 0;

                                return (
                                    <div
                                        key={acc.id}
                                        className={isSelected ? "account-card selected" : "account-card"}
                                        onClick={() => handleSelectAccount(acc.id)}
                                        role="button"
                                        tabIndex={0}
                                        onKeyDown={(e) => {
                                            if (e.key === "Enter" || e.key === " ") {
                                                e.preventDefault();
                                                handleSelectAccount(acc.id);
                                            }
                                        }}
                                    >
                                        <div className="account-card-top">
                                            <div>
                                                <span className="account-type">{acc.type}</span>
                                                <span className="muted mono"> #{acc.id}</span>
                                            </div>
                                            <span className={badgeClass}>{acc.status}</span>
                                        </div>

                                        <div className="account-balance">{formatInr(acc.balance)}</div>
                                        <div className="account-card-meta">
                                            <span className="mono muted">{acc.accountNumber}</span>
                                            <span className="muted">Limit: {formatInr(acc.dailyLimit)}</span>
                                        </div>

                                        {acc.status === "ACTIVE" && (
                                            <div className="account-card-footer">
                                                <button
                                                    type="button"
                                                    className="btn btn-danger btn-xs"
                                                    disabled={!canClose || closingAccountId === acc.id}
                                                    title={
                                                        canClose
                                                            ? "Close zero-balance account"
                                                            : "Balance must be ₹0.00 before closing"
                                                    }
                                                    onClick={(e) => {
                                                        e.stopPropagation();
                                                        void handleCloseAccount(acc);
                                                    }}
                                                >
                                                    {closingAccountId === acc.id ? "Closing..." : "Close Account"}
                                                </button>
                                            </div>
                                        )}
                                    </div>
                                );
                            })}
                        </div>
                    )}
                </section>

                {/* Transfer & Withdrawal Panel */}
                <section className="panel">
                    <div className="panel-header">
                        <div>
                            <h3>Move Funds</h3>
                            <p className="muted">Double-entry atomic writes with idempotency protection</p>
                        </div>
                    </div>

                    <div className="tab-strip" role="tablist" aria-label="Money movement">
                        <button
                            type="button"
                            role="tab"
                            aria-selected={movementTab === "transfer"}
                            className={movementTab === "transfer" ? "tab-btn active" : "tab-btn"}
                            onClick={() => {
                                setMovementTab("transfer");
                                setBannerError(null);
                            }}
                        >
                            Transfer
                        </button>
                        <button
                            type="button"
                            role="tab"
                            aria-selected={movementTab === "withdraw"}
                            className={movementTab === "withdraw" ? "tab-btn active" : "tab-btn"}
                            onClick={() => {
                                setMovementTab("withdraw");
                                setBannerError(null);
                            }}
                        >
                            Withdraw
                        </button>
                    </div>

                    {activeAccounts.length === 0 ? (
                        <div className="empty-box">
                            <p className="muted">Open an active account first to make transfers or withdrawals.</p>
                        </div>
                    ) : (
                        <form className="form-stack" onSubmit={handleMovementSubmit}>
                            {movementTab === "transfer" ? (
                                <>
                                    <label className="field">
                                        <span>From Account</span>
                                        <select
                                            required
                                            value={sourceAccountId}
                                            onChange={(e) => setSourceAccountId(e.target.value)}
                                        >
                                            {activeAccounts.map((acc) => (
                                                <option key={acc.id} value={String(acc.id)}>
                                                    #{acc.id} — {acc.accountNumber} ({formatInr(acc.balance)})
                                                </option>
                                            ))}
                                        </select>
                                    </label>

                                    <label className="field">
                                        <span>Destination Account ID</span>
                                        <input
                                            type="number"
                                            min="1"
                                            step="1"
                                            required
                                            value={destinationAccountId}
                                            onChange={(e) => setDestinationAccountId(e.target.value)}
                                            placeholder="Enter recipient Account ID (e.g. 5)"
                                        />
                                    </label>

                                    {quickDestinationTargets.length > 0 && (
                                        <div className="chip-row">
                                            <span className="muted">My other accounts:</span>
                                            {quickDestinationTargets.map((acc) => (
                                                <button
                                                    key={acc.id}
                                                    type="button"
                                                    className="chip-btn"
                                                    onClick={() => setDestinationAccountId(String(acc.id))}
                                                >
                                                    #{acc.id} ({acc.type})
                                                </button>
                                            ))}
                                        </div>
                                    )}
                                </>
                            ) : (
                                <label className="field">
                                    <span>Withdraw From Account</span>
                                    <select
                                        required
                                        value={withdrawAccountId}
                                        onChange={(e) => setWithdrawAccountId(e.target.value)}
                                    >
                                        {activeAccounts.map((acc) => (
                                            <option key={acc.id} value={String(acc.id)}>
                                                #{acc.id} — {acc.accountNumber} ({formatInr(acc.balance)})
                                            </option>
                                        ))}
                                    </select>
                                </label>
                            )}

                            <label className="field">
                                <span>Amount (INR)</span>
                                <input
                                    type="number"
                                    min="0.0001"
                                    step="any"
                                    required
                                    onWheel={(e) => e.currentTarget.blur()}
                                    value={amountInput}
                                    onChange={(e) => setAmountInput(e.target.value)}
                                    placeholder="1000.00"
                                />
                            </label>

                            <label className="field">
                                <span>Description (Optional)</span>
                                <input
                                    type="text"
                                    maxLength={255}
                                    value={descriptionInput}
                                    onChange={(e) => setDescriptionInput(e.target.value)}
                                    placeholder={movementTab === "transfer" ? "Rent / Peer transfer" : "ATM cash withdrawal"}
                                />
                            </label>

                            <button type="submit" className="btn btn-primary" disabled={submittingMove}>
                                {submittingMove
                                    ? "Processing..."
                                    : movementTab === "transfer"
                                        ? "Send Transfer"
                                        : "Withdraw Funds"}
                            </button>
                        </form>
                    )}
                </section>
            </div>

            {/* Ledger Statement Table */}
            <section className="panel">
                <div className="panel-header">
                    <div>
                        <h3>
                            Ledger Statement{" "}
                            {selectedAccount && (
                                <span className="muted mono">({selectedAccount.accountNumber})</span>
                            )}
                        </h3>
                        <p className="muted">Immutable double-entry postings ordered newest first</p>
                    </div>
                    {selectedAccountId !== null && (
                        <button
                            type="button"
                            className="btn btn-ghost btn-sm"
                            disabled={loadingLedger}
                            onClick={() => void loadLedger(selectedAccountId, pageNumber)}
                        >
                            Refresh Statement
                        </button>
                    )}
                </div>

                {ledgerError && <div className="alert alert-error">{ledgerError}</div>}

                {selectedAccountId === null ? (
                    <p className="muted">Select an account above to view its ledger statement.</p>
                ) : loadingLedger ? (
                    <p className="muted">Loading ledger entries...</p>
                ) : !ledgerPage || ledgerPage.content.length === 0 ? (
                    <div className="empty-box">
                        <p className="muted">No ledger entries posted on this account yet.</p>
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
                                        </tr>
                                    ))}
                                </tbody>
                            </table>
                        </div>

                        <div className="pagination-bar">
                            <span className="muted">
                                Showing page {ledgerPage.page + 1} of {Math.max(ledgerPage.totalPages, 1)} (
                                {ledgerPage.totalElements} total entries)
                            </span>
                            <div className="inline-actions">
                                <button
                                    type="button"
                                    className="btn btn-ghost btn-sm"
                                    disabled={ledgerPage.page <= 0 || loadingLedger}
                                    onClick={() => setPageNumber((prev) => Math.max(prev - 1, 0))}
                                >
                                    Previous
                                </button>
                                <button
                                    type="button"
                                    className="btn btn-ghost btn-sm"
                                    disabled={ledgerPage.last || loadingLedger}
                                    onClick={() => setPageNumber((prev) => prev + 1)}
                                >
                                    Next
                                </button>
                            </div>
                        </div>
                    </>
                )}
            </section>
        </div>
    );
}