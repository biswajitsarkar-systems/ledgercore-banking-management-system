import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
    AlertCircle,
    CheckCircle2,
    CreditCard,
    Loader2,
    Plus,
    RefreshCw,
    Trash2,
    Wallet,
} from "lucide-react";
import { useEffect, useMemo, useRef, useState } from "react";
import { ledgerApi, parseApiError } from "@/api/axiosClient";
import { DailyLimitGauge } from "@/components/customer/DailyLimitGauge";
import { LedgerDrawer } from "@/components/customer/LedgerDrawer";
import { MoneyMovementForm } from "@/components/customer/MoneyMovementForm";
import { TransactionHistoryTable } from "@/components/customer/TransactionHistoryTable";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { formatInr, sumMoneyStrings, toDecimal } from "@/lib/money";
import type { AccountDto, TransactionDto } from "@/types/ledger";

export function CustomerWorkspace() {
    const queryClient = useQueryClient();
    const [selectedAccountId, setSelectedAccountId] = useState<number | null>(null);
    const hasAutoSelectedRef = useRef(false);
    const [inspectedTx, setInspectedTx] = useState<TransactionDto | null>(null);
    const [showOpenForm, setShowOpenForm] = useState(false);
    const [newAccountType, setNewAccountType] = useState<"CHECKING" | "SAVINGS">("SAVINGS");
    const [feedback, setFeedback] = useState<string | null>(null);
    const [actionError, setActionError] = useState<string | null>(null);

    const accountsQuery = useQuery({
        queryKey: ["my-accounts"],
        queryFn: ledgerApi.getMyAccounts,
    });

    const statsQuery = useQuery({
        queryKey: ["dashboard-stats", "customer"],
        queryFn: () => ledgerApi.getDashboardStats({ days: 7 }),
    });

    const accounts = useMemo(() => accountsQuery.data ?? [], [accountsQuery.data]);

    useEffect(() => {
        if (accounts.length === 0) {
            setSelectedAccountId(null);
            return;
        }
        if (selectedAccountId !== null && !accounts.some((a) => a.id === selectedAccountId)) {
            setSelectedAccountId(null);
            return;
        }
        if (!hasAutoSelectedRef.current) {
            hasAutoSelectedRef.current = true;
            const firstActive = accounts.find((a) => a.status === "ACTIVE") ?? accounts[0];
            setSelectedAccountId(firstActive.id);
        }
    }, [accounts, selectedAccountId]);

    const invalidateBankingQueries = async () => {
        await Promise.all([
            queryClient.invalidateQueries({ queryKey: ["my-accounts"] }),
            queryClient.invalidateQueries({ queryKey: ["dashboard-stats"] }),
            queryClient.invalidateQueries({ queryKey: ["transactions"] }),
        ]);
    };

    const createAccountMutation = useMutation({
        mutationFn: (type: "CHECKING" | "SAVINGS") => ledgerApi.createAccount(type),
        onSuccess: async (created) => {
            setActionError(null);
            setFeedback(`Opened ${created.type} account ${created.accountNumber} (#${created.id}).`);
            setSelectedAccountId(created.id);
            setShowOpenForm(false);
            await invalidateBankingQueries();
        },
        onError: (err) => {
            setFeedback(null);
            setActionError(parseApiError(err).message);
        },
    });

    const closeAccountMutation = useMutation({
        mutationFn: (accountId: number) => ledgerApi.updateAccountStatus(accountId, "CLOSED"),
        onSuccess: async (closed) => {
            setActionError(null);
            setFeedback(`Account ${closed.accountNumber} (#${closed.id}) has been closed.`);
            await invalidateBankingQueries();
        },
        onError: (err) => {
            setFeedback(null);
            setActionError(parseApiError(err).message);
        },
    });

    const totalPortfolioBalance = useMemo(
        () => sumMoneyStrings(accounts.map((acc) => acc.balance)),
        [accounts]
    );

    const activeCount = useMemo(
        () => accounts.filter((acc) => acc.status === "ACTIVE").length,
        [accounts]
    );

    const selectedAccount: AccountDto | null = useMemo(
        () => accounts.find((acc) => acc.id === selectedAccountId) ?? null,
        [accounts, selectedAccountId]
    );

    const handleMovementSuccess = async () => {
        await invalidateBankingQueries();
    };

    const handleCloseAccount = (account: AccountDto) => {
        if (!toDecimal(account.balance).eq(0)) {
            setActionError(
                `Account #${account.id} must have a ₹0.0000 balance before closing (current: ${formatInr(account.balance, 4)}).`
            );
            return;
        }
        setActionError(null);
        setFeedback(null);
        closeAccountMutation.mutate(account.id);
    };

    return (
        <div className="space-y-6">
            <section className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
                <Card>
                    <CardHeader className="pb-2">
                        <CardDescription className="flex items-center gap-1.5">
                            <Wallet className="h-3.5 w-3.5 text-primary" />
                            Total Portfolio Balance
                        </CardDescription>
                        <CardTitle className="text-2xl font-mono">
                            {formatInr(totalPortfolioBalance)}
                        </CardTitle>
                    </CardHeader>
                    <CardContent className="text-xs text-muted-foreground">
                        {accounts.length} total account(s) in INR • exact DECIMAL(19,4)
                    </CardContent>
                </Card>

                <Card>
                    <CardHeader className="pb-2">
                        <CardDescription className="flex items-center gap-1.5">
                            <CreditCard className="h-3.5 w-3.5 text-emerald-400" />
                            Active Accounts
                        </CardDescription>
                        <CardTitle className="text-2xl font-mono">{activeCount}</CardTitle>
                    </CardHeader>
                    <CardContent className="text-xs text-muted-foreground">
                        Ready for atomic transfers &amp; withdrawals
                    </CardContent>
                </Card>

                <Card className="sm:col-span-2 lg:col-span-1">
                    <CardHeader className="pb-2">
                        <CardDescription>7-Day Cashflow (IST)</CardDescription>
                        <CardTitle className="text-2xl font-mono">
                            {statsQuery.data ? formatInr(statsQuery.data.periodNetCashflow) : "₹0.00"}
                        </CardTitle>
                    </CardHeader>
                    <CardContent className="text-xs text-muted-foreground flex items-center justify-between gap-2">
                        <span className="text-emerald-300 font-mono">
                            IN: {statsQuery.data ? formatInr(statsQuery.data.periodInflow) : "₹0.00"}
                        </span>
                        <span className="text-red-300 font-mono">
                            OUT: {statsQuery.data ? formatInr(statsQuery.data.periodOutflow) : "₹0.00"}
                        </span>
                    </CardContent>
                </Card>
            </section>

            <DailyLimitGauge
                stats={statsQuery.data}
                selectedAccountId={selectedAccountId}
                isLoading={statsQuery.isLoading}
            />

            {feedback && (
                <div className="flex items-center gap-2 rounded-lg border border-emerald-500/40 bg-emerald-500/10 px-3.5 py-2.5 text-xs text-emerald-200">
                    <CheckCircle2 className="h-4 w-4 text-emerald-400 shrink-0" />
                    <span>{feedback}</span>
                </div>
            )}

            {(actionError || accountsQuery.error) && (
                <div
                    role="alert"
                    className="flex items-center gap-2 rounded-lg border border-destructive/40 bg-destructive/10 px-3.5 py-2.5 text-xs text-red-200"
                >
                    <AlertCircle className="h-4 w-4 text-red-400 shrink-0" />
                    <span>{actionError ?? parseApiError(accountsQuery.error).message}</span>
                </div>
            )}

            <section className="grid gap-6 lg:grid-cols-12 items-start">
                <Card className="lg:col-span-5">
                    <CardHeader className="pb-3">
                        <div className="flex flex-wrap items-center justify-between gap-2">
                            <div>
                                <CardTitle>My Accounts</CardTitle>
                                <CardDescription>
                                    Click an account to scope the limit gauge &amp; history filter
                                </CardDescription>
                            </div>
                            <div className="flex items-center gap-1.5">
                                <Button
                                    size="sm"
                                    variant="outline"
                                    onClick={() => void invalidateBankingQueries()}
                                    disabled={accountsQuery.isFetching}
                                >
                                    <RefreshCw
                                        className={`h-3.5 w-3.5 ${accountsQuery.isFetching ? "animate-spin" : ""}`}
                                    />
                                </Button>
                                <Button
                                    size="sm"
                                    onClick={() => setShowOpenForm((prev) => !prev)}
                                >
                                    <Plus className="h-3.5 w-3.5" />
                                    Open Account
                                </Button>
                            </div>
                        </div>

                        {showOpenForm && (
                            <div className="mt-3 rounded-lg border border-border bg-background/70 p-3 space-y-2.5">
                                <p className="text-xs font-medium text-slate-200">
                                    Open New INR Account (Default ₹50,000.00/day cap)
                                </p>
                                <div className="flex items-center gap-2">
                                    <select
                                        aria-label="New account type"
                                        className="h-9 flex-1 rounded-md border border-input bg-background px-2.5 text-xs text-foreground"
                                        value={newAccountType}
                                        onChange={(e) =>
                                            setNewAccountType(e.target.value as "CHECKING" | "SAVINGS")
                                        }
                                    >
                                        <option value="SAVINGS">SAVINGS</option>
                                        <option value="CHECKING">CHECKING</option>
                                    </select>
                                    <Button
                                        size="sm"
                                        disabled={createAccountMutation.isPending}
                                        onClick={() => createAccountMutation.mutate(newAccountType)}
                                    >
                                        {createAccountMutation.isPending ? (
                                            <Loader2 className="h-3.5 w-3.5 animate-spin" />
                                        ) : (
                                            "Create"
                                        )}
                                    </Button>
                                </div>
                            </div>
                        )}
                    </CardHeader>

                    <CardContent className="space-y-2.5">
                        {accountsQuery.isLoading ? (
                            <div className="py-8 flex items-center justify-center text-xs text-muted-foreground gap-2">
                                <Loader2 className="h-4 w-4 animate-spin text-primary" />
                                Loading accounts...
                            </div>
                        ) : accounts.length === 0 ? (
                            <p className="py-6 text-center text-xs text-muted-foreground">
                                No accounts yet. Click <strong>Open Account</strong> to create a Checking or Savings account.
                            </p>
                        ) : (
                            <>
                                {selectedAccount && (
                                    <div className="flex items-center justify-between text-[11px] text-muted-foreground pb-1">
                                        <span>
                                            Selected: <strong className="font-mono text-slate-200">#{selectedAccount.id}</strong>
                                        </span>
                                        <button
                                            type="button"
                                            onClick={() => setSelectedAccountId(null)}
                                            className="text-primary hover:underline cursor-pointer"
                                        >
                                            Show all accounts
                                        </button>
                                    </div>
                                )}

                                {accounts.map((acc) => {
                                    const isSelected = acc.id === selectedAccountId;
                                    const statusVariant =
                                        acc.status === "ACTIVE"
                                            ? "success"
                                            : acc.status === "FROZEN"
                                                ? "warning"
                                                : "destructive";
                                    const canClose = acc.status === "ACTIVE" && toDecimal(acc.balance).eq(0);

                                    return (
                                        <div
                                            key={acc.id}
                                            onClick={() => setSelectedAccountId(acc.id)}
                                            className={`rounded-lg border p-3.5 transition cursor-pointer space-y-2 ${isSelected
                                                ? "border-primary bg-primary/10"
                                                : "border-border bg-background/50 hover:bg-secondary/40"
                                                }`}
                                        >
                                            <div className="flex items-center justify-between gap-2">
                                                <div className="flex items-center gap-2">
                                                    <span className="text-xs font-semibold tracking-wide text-slate-200">
                                                        {acc.type}
                                                    </span>
                                                    <span className="font-mono text-xs text-muted-foreground">
                                                        #{acc.id}
                                                    </span>
                                                </div>
                                                <Badge variant={statusVariant}>{acc.status}</Badge>
                                            </div>

                                            <div className="flex items-baseline justify-between gap-2">
                                                <p className="font-mono text-xl font-bold text-foreground">
                                                    {formatInr(acc.balance)}
                                                </p>
                                                <span className="font-mono text-[11px] text-muted-foreground">
                                                    Limit: {formatInr(acc.dailyLimit)}
                                                </span>
                                            </div>

                                            <div className="flex items-center justify-between gap-2 pt-1 border-t border-border/50">
                                                <code className="font-mono text-[11px] text-muted-foreground">
                                                    {acc.accountNumber}
                                                </code>
                                                {acc.status === "ACTIVE" && (
                                                    <Button
                                                        size="sm"
                                                        variant="ghost"
                                                        className="h-7 px-2 text-[11px] text-red-300 hover:text-red-200 hover:bg-red-500/15"
                                                        disabled={!canClose || closeAccountMutation.isPending}
                                                        title={
                                                            canClose
                                                                ? "Close zero-balance account"
                                                                : "Transfer or withdraw remaining balance to ₹0.0000 before closing"
                                                        }
                                                        onClick={(e) => {
                                                            e.stopPropagation();
                                                            handleCloseAccount(acc);
                                                        }}
                                                    >
                                                        <Trash2 className="h-3 w-3" />
                                                        Close
                                                    </Button>
                                                )}
                                            </div>
                                        </div>
                                    );
                                })}
                            </>
                        )}
                    </CardContent>
                </Card>

                <div className="lg:col-span-7">
                    <MoneyMovementForm
                        accounts={accounts}
                        selectedAccountId={selectedAccountId}
                        onSuccess={() => void handleMovementSuccess()}
                        onInspectTransaction={(tx) => setInspectedTx(tx)}
                    />
                </div>
            </section>

            <TransactionHistoryTable
                accounts={accounts}
                selectedAccountId={selectedAccountId}
                onSelectTransaction={(tx) => setInspectedTx(tx)}
            />

            <LedgerDrawer transaction={inspectedTx} onClose={() => setInspectedTx(null)} />
        </div>
    );
}