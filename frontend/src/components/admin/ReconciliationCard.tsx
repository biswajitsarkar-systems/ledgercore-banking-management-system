import { useQuery } from "@tanstack/react-query";
import { AlertTriangle, CheckCircle2, Loader2, RefreshCw, Scale } from "lucide-react";
import { ledgerApi, parseApiError } from "@/api/axiosClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { formatInr } from "@/lib/money";

export function ReconciliationCard() {
    const query = useQuery({
        queryKey: ["admin-reconciliation"],
        queryFn: ledgerApi.getReconciliationReport,
    });

    const report = query.data;

    return (
        <Card>
            <CardHeader className="pb-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex items-center gap-2">
                        <Scale className="h-4 w-4 text-primary" />
                        <CardTitle>Double-Entry Reconciliation Audit</CardTitle>
                        {report && (
                            <Badge variant={report.balanced ? "success" : "destructive"}>
                                {report.balanced ? "BALANCED" : "DISCREPANCY DETECTED"}
                            </Badge>
                        )}
                    </div>
                    <Button
                        size="sm"
                        variant="outline"
                        disabled={query.isFetching}
                        onClick={() => void query.refetch()}
                    >
                        <RefreshCw className={`h-3.5 w-3.5 ${query.isFetching ? "animate-spin" : ""}`} />
                        Run Live Audit
                    </Button>
                </div>
                <CardDescription>
                    Verifies global SUM(CREDIT) − SUM(DEBIT) = 0.0000 and compares every account balance against append-only ledger_entries
                </CardDescription>
            </CardHeader>

            <CardContent className="space-y-4">
                {query.isLoading ? (
                    <div className="py-6 flex items-center justify-center text-xs text-muted-foreground gap-2">
                        <Loader2 className="h-4 w-4 animate-spin text-primary" />
                        Running live reconciliation across accounts &amp; ledger_entries...
                    </div>
                ) : query.error ? (
                    <div
                        role="alert"
                        className="rounded-lg border border-destructive/40 bg-destructive/10 px-3 py-2 text-xs text-red-200"
                    >
                        {parseApiError(query.error).message}
                    </div>
                ) : report ? (
                    <>
                        <div
                            className={`flex flex-wrap items-center justify-between gap-2 rounded-lg border px-3.5 py-2.5 text-xs ${report.balanced
                                ? "border-emerald-500/40 bg-emerald-500/10 text-emerald-200"
                                : "border-destructive/40 bg-destructive/10 text-red-200"
                                }`}
                        >
                            <div className="flex items-center gap-2">
                                {report.balanced ? (
                                    <CheckCircle2 className="h-4 w-4 text-emerald-400 shrink-0" />
                                ) : (
                                    <AlertTriangle className="h-4 w-4 text-red-400 shrink-0" />
                                )}
                                <span>
                                    {report.balanced
                                        ? "All accounting invariants satisfied with zero drift."
                                        : `${report.discrepancies.length} account balance mismatch(es) found!`}
                                </span>
                            </div>
                            <span className="font-mono text-[11px] opacity-85">
                                Checked:{" "}
                                {new Date(report.checkedAt).toLocaleString("en-IN", {
                                    timeZone: "Asia/Kolkata",
                                    dateStyle: "short",
                                    timeStyle: "medium",
                                })}
                            </span>
                        </div>

                        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-5 text-xs">
                            <div className="rounded-lg border border-border/70 bg-background/50 p-3">
                                <p className="text-muted-foreground">Global Ledger Sum</p>
                                <p className="mt-1 font-mono text-sm font-bold text-emerald-300">
                                    {formatInr(report.globalLedgerSignedSum, 4)}
                                </p>
                            </div>
                            <div className="rounded-lg border border-border/70 bg-background/50 p-3">
                                <p className="text-muted-foreground">Global Accounts Sum</p>
                                <p className="mt-1 font-mono text-sm font-bold text-emerald-300">
                                    {formatInr(report.globalAccountsBalanceSum, 4)}
                                </p>
                            </div>
                            <div className="rounded-lg border border-border/70 bg-background/50 p-3">
                                <p className="text-muted-foreground">Accounts Checked</p>
                                <p className="mt-1 font-mono text-sm font-bold text-foreground">
                                    {report.totalAccountsChecked}
                                </p>
                            </div>
                            <div className="rounded-lg border border-border/70 bg-background/50 p-3">
                                <p className="text-muted-foreground">Transactions</p>
                                <p className="mt-1 font-mono text-sm font-bold text-foreground">
                                    {report.totalTransactions}
                                </p>
                            </div>
                            <div className="rounded-lg border border-border/70 bg-background/50 p-3">
                                <p className="text-muted-foreground">Ledger Entries</p>
                                <p className="mt-1 font-mono text-sm font-bold text-foreground">
                                    {report.totalLedgerEntries}
                                </p>
                            </div>
                        </div>

                        {report.discrepancies.length > 0 && (
                            <div className="overflow-x-auto rounded-lg border border-destructive/40">
                                <table className="w-full text-left text-xs border-collapse">
                                    <thead className="bg-destructive/15 text-red-200">
                                        <tr>
                                            <th className="px-3 py-2">Account</th>
                                            <th className="px-3 py-2">Type</th>
                                            <th className="px-3 py-2">Stored</th>
                                            <th className="px-3 py-2">Ledger Computed</th>
                                            <th className="px-3 py-2">Drift</th>
                                        </tr>
                                    </thead>
                                    <tbody className="divide-y divide-border/70 font-mono">
                                        {report.discrepancies.map((item) => (
                                            <tr key={item.accountId}>
                                                <td className="px-3 py-2">
                                                    #{item.accountId} {item.accountNumber}
                                                </td>
                                                <td className="px-3 py-2">{item.accountType}</td>
                                                <td className="px-3 py-2">{formatInr(item.storedBalance, 4)}</td>
                                                <td className="px-3 py-2">{formatInr(item.ledgerComputedBalance, 4)}</td>
                                                <td className="px-3 py-2 text-red-300">
                                                    {formatInr(item.discrepancy, 4)}
                                                </td>
                                            </tr>
                                        ))}
                                    </tbody>
                                </table>
                            </div>
                        )}
                    </>
                ) : null}
            </CardContent>
        </Card>
    );
}