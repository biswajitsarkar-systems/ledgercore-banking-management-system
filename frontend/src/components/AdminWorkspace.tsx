import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
    AlertCircle,
    CheckCircle2,
    ChevronLeft,
    ChevronRight,
    Eye,
    Landmark,
    Loader2,
    Lock,
    RefreshCw,
    RotateCcw,
    Search,
    SlidersHorizontal,
    Unlock,
    Users,
} from "lucide-react";
import { useEffect, useMemo, useState } from "react";
import { ledgerApi, parseApiError } from "@/api/axiosClient";
import { AdminDepositCard } from "@/components/admin/AdminDepositCard";
import { CashflowChartCard } from "@/components/admin/CashflowChartCard";
import { ReconciliationCard } from "@/components/admin/ReconciliationCard";
import { ReversalModal } from "@/components/admin/ReversalModal";
import { LedgerDrawer } from "@/components/customer/LedgerDrawer";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import {
    formatInr,
    nonNegativeMoneySchema,
    sumMoneyStrings,
    toApiMoneyString,
} from "@/lib/money";
import type {
    AccountDto,
    AccountStatus,
    TransactionDto,
    TransactionType,
} from "@/types/ledger";

export function AdminWorkspace() {
    const queryClient = useQueryClient();

    const [days, setDays] = useState<number>(7);
    const [accountStatusFilter, setAccountStatusFilter] = useState<AccountStatus | "">("");
    const [limitDrafts, setLimitDrafts] = useState<Record<number, string>>({});
    const [limitErrors, setLimitErrors] = useState<Record<number, string>>({});

    const [txSearchInput, setTxSearchInput] = useState("");
    const [txDebouncedQuery, setTxDebouncedQuery] = useState("");
    const [txTypeFilter, setTxTypeFilter] = useState<TransactionType | "">("");
    const [txPage, setTxPage] = useState(0);

    const [inspectedTx, setInspectedTx] = useState<TransactionDto | null>(null);
    const [reversalTarget, setReversalTarget] = useState<TransactionDto | null>(null);
    const [feedback, setFeedback] = useState<string | null>(null);
    const [actionError, setActionError] = useState<string | null>(null);

    useEffect(() => {
        const timer = window.setTimeout(() => {
            setTxDebouncedQuery(txSearchInput.trim());
            setTxPage(0);
        }, 300);
        return () => window.clearTimeout(timer);
    }, [txSearchInput]);

    const accountsQuery = useQuery({
        queryKey: ["admin-accounts", accountStatusFilter || "ALL"],
        queryFn: () =>
            ledgerApi.listAdminAccounts(accountStatusFilter ? accountStatusFilter : undefined),
    });

    const allAccountsQuery = useQuery({
        queryKey: ["admin-accounts", "ALL"],
        queryFn: () => ledgerApi.listAdminAccounts(),
    });

    const statsQuery = useQuery({
        queryKey: ["dashboard-stats", "admin", days],
        queryFn: () => ledgerApi.getDashboardStats({ days, allAccounts: true }),
    });

    const txQueryParams = useMemo(
        () => ({
            q: txDebouncedQuery || undefined,
            type: txTypeFilter || undefined,
            page: txPage,
            size: 10,
            sortBy: "createdAt" as const,
            sortDir: "desc" as const,
        }),
        [txDebouncedQuery, txTypeFilter, txPage]
    );

    const transactionsQuery = useQuery({
        queryKey: ["admin-transactions", txQueryParams],
        queryFn: () => ledgerApi.searchTransactions(txQueryParams),
    });

    const invalidateAdminQueries = async () => {
        await Promise.all([
            queryClient.invalidateQueries({ queryKey: ["admin-accounts"] }),
            queryClient.invalidateQueries({ queryKey: ["admin-reconciliation"] }),
            queryClient.invalidateQueries({ queryKey: ["admin-transactions"] }),
            queryClient.invalidateQueries({ queryKey: ["dashboard-stats"] }),
            queryClient.invalidateQueries({ queryKey: ["my-accounts"] }),
            queryClient.invalidateQueries({ queryKey: ["transactions"] }),
        ]);
    };

    const statusMutation = useMutation({
        mutationFn: ({ accountId, status }: { accountId: number; status: AccountStatus }) =>
            ledgerApi.updateAccountStatus(accountId, status),
        onSuccess: async (updated) => {
            setActionError(null);
            setFeedback(
                `Account #${updated.id} (${updated.accountNumber}) status updated to ${updated.status}.`
            );
            await invalidateAdminQueries();
        },
        onError: (err) => {
            setFeedback(null);
            setActionError(parseApiError(err).message);
        },
    });

    const dailyLimitMutation = useMutation({
        mutationFn: ({ accountId, dailyLimit }: { accountId: number; dailyLimit: string }) =>
            ledgerApi.updateAdminDailyLimit(accountId, dailyLimit),
        onSuccess: async (updated) => {
            setActionError(null);
            setLimitErrors((prev) => {
                const copy = { ...prev };
                delete copy[updated.id];
                return copy;
            });
            setLimitDrafts((prev) => {
                const copy = { ...prev };
                delete copy[updated.id];
                return copy;
            });
            setFeedback(
                `Updated daily limit for Account #${updated.id} to ${formatInr(updated.dailyLimit)}.`
            );
            await invalidateAdminQueries();
        },
        onError: (err) => {
            setFeedback(null);
            setActionError(parseApiError(err).message);
        },
    });

    const allCustomerAccounts = useMemo(
        () => allAccountsQuery.data ?? [],
        [allAccountsQuery.data]
    );
    const filteredAccounts = useMemo(
        () => accountsQuery.data ?? [],
        [accountsQuery.data]
    );

    const totalCustomerDeposits = useMemo(
        () => sumMoneyStrings(allCustomerAccounts.map((acc) => acc.balance)),
        [allCustomerAccounts]
    );

    const activeCount = useMemo(
        () => allCustomerAccounts.filter((acc) => acc.status === "ACTIVE").length,
        [allCustomerAccounts]
    );

    const frozenCount = useMemo(
        () => allCustomerAccounts.filter((acc) => acc.status === "FROZEN").length,
        [allCustomerAccounts]
    );

    const reversedTxIds = useMemo(() => {
        const ids = new Set<number>();
        for (const tx of transactionsQuery.data?.content ?? []) {
            if (tx.reversesTransactionId !== null) {
                ids.add(tx.reversesTransactionId);
            }
        }
        return ids;
    }, [transactionsQuery.data]);

    const handleSaveDailyLimit = (acc: AccountDto) => {
        const raw = (limitDrafts[acc.id] ?? acc.dailyLimit).trim();
        const parsed = nonNegativeMoneySchema.safeParse(raw);
        if (!parsed.success) {
            setLimitErrors((prev) => ({
                ...prev,
                [acc.id]: parsed.error.issues[0]?.message ?? "Invalid daily limit",
            }));
            return;
        }

        setLimitErrors((prev) => {
            const copy = { ...prev };
            delete copy[acc.id];
            return copy;
        });

        dailyLimitMutation.mutate({
            accountId: acc.id,
            dailyLimit: toApiMoneyString(parsed.data),
        });
    };

    return (
        <div className="space-y-6">
            <section className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
                <Card>
                    <CardHeader className="pb-2">
                        <CardDescription className="flex items-center gap-1.5">
                            <Landmark className="h-3.5 w-3.5 text-primary" />
                            Total Customer Balances
                        </CardDescription>
                        <CardTitle className="text-2xl font-mono">
                            {formatInr(totalCustomerDeposits)}
                        </CardTitle>
                    </CardHeader>
                    <CardContent className="text-xs text-muted-foreground">
                        Excluding SYSTEM_CASH settlement ledger
                    </CardContent>
                </Card>

                <Card>
                    <CardHeader className="pb-2">
                        <CardDescription className="flex items-center gap-1.5">
                            <Users className="h-3.5 w-3.5 text-emerald-400" />
                            Active Customer Accounts
                        </CardDescription>
                        <CardTitle className="text-2xl font-mono">{activeCount}</CardTitle>
                    </CardHeader>
                    <CardContent className="text-xs text-muted-foreground">
                        Out of {allCustomerAccounts.length} customer account(s)
                    </CardContent>
                </Card>

                <Card>
                    <CardHeader className="pb-2">
                        <CardDescription className="flex items-center gap-1.5">
                            <Lock className="h-3.5 w-3.5 text-amber-400" />
                            Frozen Accounts
                        </CardDescription>
                        <CardTitle className="text-2xl font-mono text-amber-300">{frozenCount}</CardTitle>
                    </CardHeader>
                    <CardContent className="text-xs text-muted-foreground">
                        Blocked from debits/credits (reversals still permitted)
                    </CardContent>
                </Card>

                <Card>
                    <CardHeader className="pb-2">
                        <CardDescription>Today&apos;s Outbound Volume (IST)</CardDescription>
                        <CardTitle className="text-2xl font-mono">
                            {statsQuery.data ? formatInr(statsQuery.data.totalDailyLimitUsed) : "₹0.00"}
                        </CardTitle>
                    </CardHeader>
                    <CardContent className="text-xs text-muted-foreground font-mono">
                        Cap: {statsQuery.data ? formatInr(statsQuery.data.totalDailyLimit) : "₹0.00"}
                    </CardContent>
                </Card>
            </section>

            {feedback && (
                <div className="flex items-center gap-2 rounded-lg border border-emerald-500/40 bg-emerald-500/10 px-3.5 py-2.5 text-xs text-emerald-200">
                    <CheckCircle2 className="h-4 w-4 text-emerald-400 shrink-0" />
                    <span>{feedback}</span>
                </div>
            )}

            {actionError && (
                <div
                    role="alert"
                    className="flex items-center gap-2 rounded-lg border border-destructive/40 bg-destructive/10 px-3.5 py-2.5 text-xs text-red-200"
                >
                    <AlertCircle className="h-4 w-4 text-red-400 shrink-0" />
                    <span>{actionError}</span>
                </div>
            )}

            <section className="grid gap-6 lg:grid-cols-12 items-start">
                <div className="lg:col-span-7">
                    <CashflowChartCard
                        stats={statsQuery.data}
                        days={days}
                        onDaysChange={setDays}
                        isLoading={statsQuery.isLoading}
                    />
                </div>
                <div className="lg:col-span-5">
                    <AdminDepositCard
                        accounts={allCustomerAccounts}
                        onSuccess={() => void invalidateAdminQueries()}
                        onInspectTransaction={(tx) => setInspectedTx(tx)}
                    />
                </div>
            </section>

            <ReconciliationCard />

            <Card>
                <CardHeader className="pb-3">
                    <div className="flex flex-wrap items-center justify-between gap-3">
                        <div>
                            <div className="flex items-center gap-2">
                                <SlidersHorizontal className="h-4 w-4 text-primary" />
                                <CardTitle>Customer Accounts Governance</CardTitle>
                            </div>
                            <CardDescription className="mt-1">
                                Freeze/unfreeze customer accounts or adjust per-account IST daily outbound limits
                            </CardDescription>
                        </div>

                        <div className="flex items-center gap-2">
                            <select
                                aria-label="Filter accounts by status"
                                className="h-8 rounded-md border border-input bg-background px-2.5 text-xs text-foreground"
                                value={accountStatusFilter}
                                onChange={(e) =>
                                    setAccountStatusFilter(e.target.value as AccountStatus | "")
                                }
                            >
                                <option value="">All Statuses</option>
                                <option value="ACTIVE">ACTIVE</option>
                                <option value="FROZEN">FROZEN</option>
                                <option value="CLOSED">CLOSED</option>
                            </select>
                            <Button
                                size="sm"
                                variant="outline"
                                disabled={accountsQuery.isFetching}
                                onClick={() => void invalidateAdminQueries()}
                            >
                                <RefreshCw
                                    className={`h-3.5 w-3.5 ${accountsQuery.isFetching ? "animate-spin" : ""}`}
                                />
                                Refresh
                            </Button>
                        </div>
                    </div>
                </CardHeader>

                <CardContent>
                    <div className="overflow-x-auto rounded-lg border border-border">
                        <table className="w-full text-left border-collapse text-xs">
                            <thead className="bg-secondary/50 text-[11px] uppercase tracking-wider text-muted-foreground">
                                <tr>
                                    <th className="px-3.5 py-2.5">Account</th>
                                    <th className="px-3.5 py-2.5">Owner</th>
                                    <th className="px-3.5 py-2.5">Status</th>
                                    <th className="px-3.5 py-2.5">Balance (INR)</th>
                                    <th className="px-3.5 py-2.5">Daily Limit (INR)</th>
                                    <th className="px-3.5 py-2.5 text-right">Controls</th>
                                </tr>
                            </thead>
                            <tbody className="divide-y divide-border/70">
                                {accountsQuery.isLoading ? (
                                    <tr>
                                        <td colSpan={6} className="px-4 py-8 text-center text-muted-foreground">
                                            <Loader2 className="h-4 w-4 animate-spin inline mr-2" />
                                            Loading customer accounts...
                                        </td>
                                    </tr>
                                ) : filteredAccounts.length === 0 ? (
                                    <tr>
                                        <td colSpan={6} className="px-4 py-8 text-center text-muted-foreground">
                                            No customer accounts match the selected filter.
                                        </td>
                                    </tr>
                                ) : (
                                    filteredAccounts.map((acc) => {
                                        const statusVariant =
                                            acc.status === "ACTIVE"
                                                ? "success"
                                                : acc.status === "FROZEN"
                                                    ? "warning"
                                                    : "destructive";
                                        const draftValue = limitDrafts[acc.id] ?? acc.dailyLimit;
                                        const rowError = limitErrors[acc.id];

                                        return (
                                            <tr key={acc.id} className="hover:bg-secondary/30 transition-colors">
                                                <td className="px-3.5 py-3">
                                                    <div className="font-mono font-semibold text-slate-200">
                                                        #{acc.id} • {acc.type}
                                                    </div>
                                                    <div className="font-mono text-[11px] text-muted-foreground">
                                                        {acc.accountNumber}
                                                    </div>
                                                </td>

                                                <td className="px-3.5 py-3 font-mono text-muted-foreground">
                                                    User #{acc.ownerUserId}
                                                </td>

                                                <td className="px-3.5 py-3">
                                                    <Badge variant={statusVariant}>{acc.status}</Badge>
                                                </td>

                                                <td className="px-3.5 py-3 font-mono font-semibold text-foreground whitespace-nowrap">
                                                    {formatInr(acc.balance)}
                                                </td>

                                                <td className="px-3.5 py-3">
                                                    {acc.status === "CLOSED" ? (
                                                        <span className="font-mono text-muted-foreground">
                                                            {formatInr(acc.dailyLimit)}
                                                        </span>
                                                    ) : (
                                                        <div className="space-y-1">
                                                            <div className="flex items-center gap-1.5">
                                                                <Input
                                                                    aria-label={`Daily limit for account ${acc.id}`}
                                                                    className="h-8 w-32 font-mono text-xs"
                                                                    inputMode="decimal"
                                                                    value={draftValue}
                                                                    onChange={(e) =>
                                                                        setLimitDrafts((prev) => ({
                                                                            ...prev,
                                                                            [acc.id]: e.target.value,
                                                                        }))
                                                                    }
                                                                />
                                                                <Button
                                                                    size="sm"
                                                                    variant="secondary"
                                                                    disabled={dailyLimitMutation.isPending}
                                                                    onClick={() => handleSaveDailyLimit(acc)}
                                                                >
                                                                    Save
                                                                </Button>
                                                            </div>
                                                            {rowError && (
                                                                <p className="text-[11px] text-red-400">{rowError}</p>
                                                            )}
                                                        </div>
                                                    )}
                                                </td>

                                                <td className="px-3.5 py-3 text-right whitespace-nowrap">
                                                    {acc.status === "ACTIVE" && (
                                                        <Button
                                                            size="sm"
                                                            variant="outline"
                                                            className="text-amber-300 border-amber-500/40 hover:bg-amber-500/15"
                                                            disabled={statusMutation.isPending}
                                                            onClick={() =>
                                                                statusMutation.mutate({
                                                                    accountId: acc.id,
                                                                    status: "FROZEN",
                                                                })
                                                            }
                                                        >
                                                            <Lock className="h-3.5 w-3.5" />
                                                            Freeze
                                                        </Button>
                                                    )}
                                                    {acc.status === "FROZEN" && (
                                                        <Button
                                                            size="sm"
                                                            variant="outline"
                                                            className="text-emerald-300 border-emerald-500/40 hover:bg-emerald-500/15"
                                                            disabled={statusMutation.isPending}
                                                            onClick={() =>
                                                                statusMutation.mutate({
                                                                    accountId: acc.id,
                                                                    status: "ACTIVE",
                                                                })
                                                            }
                                                        >
                                                            <Unlock className="h-3.5 w-3.5" />
                                                            Unfreeze
                                                        </Button>
                                                    )}
                                                    {acc.status === "CLOSED" && (
                                                        <span className="text-[11px] text-muted-foreground">Closed</span>
                                                    )}
                                                </td>
                                            </tr>
                                        );
                                    })
                                )}
                            </tbody>
                        </table>
                    </div>
                </CardContent>
            </Card>

            <Card>
                <CardHeader className="pb-3">
                    <div className="flex flex-wrap items-center justify-between gap-3">
                        <div>
                            <div className="flex items-center gap-2">
                                <RotateCcw className="h-4 w-4 text-amber-400" />
                                <CardTitle>Platform Transactions &amp; Reversal Console</CardTitle>
                            </div>
                            <CardDescription className="mt-1">
                                Inspect any platform ledger transaction or issue a compensating REVERSAL entry
                            </CardDescription>
                        </div>

                        <div className="flex flex-wrap items-center gap-2">
                            <div className="relative">
                                <Search className="h-3.5 w-3.5 text-muted-foreground absolute left-2.5 top-2.5" />
                                <Input
                                    className="h-8 w-56 pl-8 text-xs"
                                    placeholder="Search reference, desc, account..."
                                    value={txSearchInput}
                                    onChange={(e) => setTxSearchInput(e.target.value)}
                                />
                            </div>

                            <select
                                aria-label="Filter platform transactions by type"
                                className="h-8 rounded-md border border-input bg-background px-2.5 text-xs text-foreground"
                                value={txTypeFilter}
                                onChange={(e) => {
                                    setTxTypeFilter(e.target.value as TransactionType | "");
                                    setTxPage(0);
                                }}
                            >
                                <option value="">All Types</option>
                                <option value="TRANSFER">TRANSFER</option>
                                <option value="DEPOSIT">DEPOSIT</option>
                                <option value="WITHDRAWAL">WITHDRAWAL</option>
                                <option value="REVERSAL">REVERSAL</option>
                            </select>
                        </div>
                    </div>
                </CardHeader>

                <CardContent className="space-y-4">
                    {transactionsQuery.error && (
                        <div
                            role="alert"
                            className="rounded-lg border border-destructive/40 bg-destructive/10 px-3 py-2 text-xs text-red-200"
                        >
                            {parseApiError(transactionsQuery.error).message}
                        </div>
                    )}

                    <div className="overflow-x-auto rounded-lg border border-border">
                        <table className="w-full text-left border-collapse text-xs">
                            <thead className="bg-secondary/50 text-[11px] uppercase tracking-wider text-muted-foreground">
                                <tr>
                                    <th className="px-3.5 py-2.5">Reference</th>
                                    <th className="px-3.5 py-2.5">Type</th>
                                    <th className="px-3.5 py-2.5">Amount (INR)</th>
                                    <th className="px-3.5 py-2.5">Description</th>
                                    <th className="px-3.5 py-2.5">Timestamp (IST)</th>
                                    <th className="px-3.5 py-2.5 text-right">Actions</th>
                                </tr>
                            </thead>
                            <tbody className="divide-y divide-border/70">
                                {transactionsQuery.isLoading ? (
                                    <tr>
                                        <td colSpan={6} className="px-4 py-8 text-center text-muted-foreground">
                                            <Loader2 className="h-4 w-4 animate-spin inline mr-2" />
                                            Loading platform transactions...
                                        </td>
                                    </tr>
                                ) : (transactionsQuery.data?.content.length ?? 0) === 0 ? (
                                    <tr>
                                        <td colSpan={6} className="px-4 py-8 text-center text-muted-foreground">
                                            No transactions found.
                                        </td>
                                    </tr>
                                ) : (
                                    transactionsQuery.data?.content.map((tx) => {
                                        const amount = tx.entries[0]?.amount ?? "0.0000";
                                        const variant =
                                            tx.type === "DEPOSIT"
                                                ? "success"
                                                : tx.type === "REVERSAL"
                                                    ? "warning"
                                                    : tx.type === "WITHDRAWAL"
                                                        ? "destructive"
                                                        : "default";
                                        const alreadyReversedInPage = reversedTxIds.has(tx.id);

                                        return (
                                            <tr
                                                key={tx.id}
                                                className="hover:bg-secondary/30 transition-colors cursor-pointer"
                                                onClick={() => setInspectedTx(tx)}
                                            >
                                                <td className="px-3.5 py-2.5 font-mono text-slate-200">
                                                    <div>{tx.referenceId}</div>
                                                    <div className="text-[11px] text-muted-foreground">
                                                        #{tx.id}
                                                        {tx.reversesTransactionId !== null
                                                            ? ` • rev #${tx.reversesTransactionId}`
                                                            : ""}
                                                    </div>
                                                </td>
                                                <td className="px-3.5 py-2.5">
                                                    <Badge variant={variant}>{tx.type}</Badge>
                                                </td>
                                                <td className="px-3.5 py-2.5 font-mono font-semibold text-foreground whitespace-nowrap">
                                                    {formatInr(amount)}
                                                </td>
                                                <td className="px-3.5 py-2.5 text-slate-300 max-w-[220px] truncate">
                                                    {tx.description || "—"}
                                                </td>
                                                <td className="px-3.5 py-2.5 font-mono text-[11px] text-muted-foreground whitespace-nowrap">
                                                    {new Date(tx.createdAt).toLocaleString("en-IN", {
                                                        timeZone: "Asia/Kolkata",
                                                        dateStyle: "short",
                                                        timeStyle: "short",
                                                    })}
                                                </td>
                                                <td
                                                    className="px-3.5 py-2.5 text-right whitespace-nowrap space-x-1.5"
                                                    onClick={(e) => e.stopPropagation()}
                                                >
                                                    <Button
                                                        size="sm"
                                                        variant="ghost"
                                                        onClick={() => setInspectedTx(tx)}
                                                    >
                                                        <Eye className="h-3.5 w-3.5" />
                                                        Legs
                                                    </Button>
                                                    {tx.type !== "REVERSAL" && (
                                                        <Button
                                                            size="sm"
                                                            variant="outline"
                                                            className="text-amber-300 border-amber-500/40 hover:bg-amber-500/15"
                                                            disabled={alreadyReversedInPage}
                                                            title={
                                                                alreadyReversedInPage
                                                                    ? "Already reversed"
                                                                    : "Issue compensating reversal"
                                                            }
                                                            onClick={() => setReversalTarget(tx)}
                                                        >
                                                            <RotateCcw className="h-3.5 w-3.5" />
                                                            {alreadyReversedInPage ? "Reversed" : "Reverse"}
                                                        </Button>
                                                    )}
                                                </td>
                                            </tr>
                                        );
                                    })
                                )}
                            </tbody>
                        </table>
                    </div>

                    <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-muted-foreground">
                        <span>
                            Page{" "}
                            <strong className="text-foreground">
                                {(transactionsQuery.data?.page ?? 0) + 1}
                            </strong>{" "}
                            of{" "}
                            <strong className="text-foreground">
                                {Math.max(1, transactionsQuery.data?.totalPages ?? 1)}
                            </strong>{" "}
                            • {transactionsQuery.data?.totalElements ?? 0} total transaction(s)
                        </span>

                        <div className="flex items-center gap-2">
                            <Button
                                size="sm"
                                variant="outline"
                                disabled={txPage <= 0 || transactionsQuery.isFetching}
                                onClick={() => setTxPage((p) => Math.max(0, p - 1))}
                            >
                                <ChevronLeft className="h-3.5 w-3.5" />
                                Prev
                            </Button>
                            <Button
                                size="sm"
                                variant="outline"
                                disabled={
                                    !transactionsQuery.data ||
                                    transactionsQuery.data.last ||
                                    transactionsQuery.isFetching
                                }
                                onClick={() => setTxPage((p) => p + 1)}
                            >
                                Next
                                <ChevronRight className="h-3.5 w-3.5" />
                            </Button>
                        </div>
                    </div>
                </CardContent>
            </Card>

            <LedgerDrawer transaction={inspectedTx} onClose={() => setInspectedTx(null)} />

            <ReversalModal
                transaction={reversalTarget}
                onClose={() => setReversalTarget(null)}
                onSuccess={(reversalTx) => {
                    setReversalTarget(null);
                    setFeedback(
                        `Compensating reversal ${reversalTx.referenceId} posted for Transaction #${reversalTx.reversesTransactionId}.`
                    );
                    setInspectedTx(reversalTx);
                    void invalidateAdminQueries();
                }}
            />
        </div>
    );
}