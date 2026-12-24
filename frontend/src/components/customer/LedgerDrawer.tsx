import Decimal from "decimal.js";
import { ArrowDownLeft, ArrowUpRight, CheckCircle2, Copy, Scale, X } from "lucide-react";
import { useEffect, useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { formatInr, toDecimal } from "@/lib/money";
import type { TransactionDto } from "@/types/ledger";

interface LedgerDrawerProps {
    transaction: TransactionDto | null;
    onClose: () => void;
}

export function LedgerDrawer({ transaction, onClose }: LedgerDrawerProps) {
    const [copiedRef, setCopiedRef] = useState(false);

    useEffect(() => {
        if (!transaction) {
            return;
        }
        const handleKeyDown = (event: KeyboardEvent) => {
            if (event.key === "Escape") {
                onClose();
            }
        };
        window.addEventListener("keydown", handleKeyDown);
        return () => window.removeEventListener("keydown", handleKeyDown);
    }, [transaction, onClose]);

    if (!transaction) {
        return null;
    }

    const debitTotal = transaction.entries.reduce(
        (sum, entry) => (entry.direction === "DEBIT" ? sum.plus(toDecimal(entry.amount)) : sum),
        new Decimal(0)
    );
    const creditTotal = transaction.entries.reduce(
        (sum, entry) => (entry.direction === "CREDIT" ? sum.plus(toDecimal(entry.amount)) : sum),
        new Decimal(0)
    );
    const isZeroSumBalanced = debitTotal.eq(creditTotal) && transaction.entries.length >= 2;

    const handleCopyRef = () => {
        if (typeof navigator !== "undefined" && navigator.clipboard) {
            void navigator.clipboard.writeText(transaction.referenceId);
            setCopiedRef(true);
            window.setTimeout(() => setCopiedRef(false), 1800);
        }
    };

    return (
        <div
            className="fixed inset-0 z-50 flex justify-end bg-black/65 backdrop-blur-xs"
            role="dialog"
            aria-modal="true"
            aria-label="Double-Entry Ledger Inspector"
            data-testid="ledger-drawer"
            onClick={onClose}
        >
            <div
                className="h-full w-full max-w-lg overflow-y-auto border-l border-border bg-card p-6 shadow-2xl space-y-5"
                onClick={(e) => e.stopPropagation()}
            >
                <div className="flex items-start justify-between gap-3 border-b border-border pb-4">
                    <div className="space-y-1">
                        <div className="flex items-center gap-2">
                            <Scale className="h-4 w-4 text-primary" />
                            <h2 className="text-base font-semibold">Double-Entry Ledger Inspector</h2>
                        </div>
                        <p className="text-xs text-muted-foreground">
                            Append-only immutable journal legs for Transaction #{transaction.id}
                        </p>
                    </div>
                    <Button variant="ghost" size="icon" onClick={onClose} aria-label="Close drawer">
                        <X className="h-4 w-4" />
                    </Button>
                </div>

                <div className="rounded-lg border border-border/80 bg-background/50 p-4 space-y-3 text-xs">
                    <div className="flex items-center justify-between gap-2">
                        <span className="text-muted-foreground">Reference ID</span>
                        <div className="flex items-center gap-1.5">
                            <code className="font-mono text-slate-200">{transaction.referenceId}</code>
                            <button
                                type="button"
                                onClick={handleCopyRef}
                                className="text-muted-foreground hover:text-foreground cursor-pointer"
                                title="Copy reference ID"
                            >
                                <Copy className="h-3.5 w-3.5" />
                            </button>
                            {copiedRef && <span className="text-[11px] text-emerald-400">Copied</span>}
                        </div>
                    </div>

                    <div className="flex items-center justify-between">
                        <span className="text-muted-foreground">Type</span>
                        <Badge
                            variant={
                                transaction.type === "REVERSAL"
                                    ? "warning"
                                    : transaction.type === "DEPOSIT"
                                        ? "success"
                                        : "default"
                            }
                        >
                            {transaction.type}
                        </Badge>
                    </div>

                    {transaction.reversesTransactionId !== null && (
                        <div className="flex items-center justify-between">
                            <span className="text-muted-foreground">Reverses Transaction</span>
                            <span className="font-mono text-amber-300">#{transaction.reversesTransactionId}</span>
                        </div>
                    )}

                    <div className="flex items-center justify-between">
                        <span className="text-muted-foreground">Recorded At (IST)</span>
                        <span className="font-mono text-slate-200">
                            {new Date(transaction.createdAt).toLocaleString("en-IN", {
                                timeZone: "Asia/Kolkata",
                                dateStyle: "medium",
                                timeStyle: "medium",
                            })}
                        </span>
                    </div>

                    <div className="flex items-start justify-between gap-4">
                        <span className="text-muted-foreground">Description</span>
                        <span className="text-right text-slate-200">
                            {transaction.description || "—"}
                        </span>
                    </div>
                </div>

                <div className="flex items-center justify-between rounded-lg border border-emerald-500/30 bg-emerald-500/10 px-3.5 py-2.5 text-xs">
                    <div className="flex items-center gap-2 text-emerald-200">
                        <CheckCircle2 className="h-4 w-4 text-emerald-400 shrink-0" />
                        <span>
                            {isZeroSumBalanced
                                ? "Double-Entry Invariant Verified (DEBIT = CREDIT)"
                                : "Entry Balance Check"}
                        </span>
                    </div>
                    <span className="font-mono font-semibold text-emerald-300">
                        Δ {formatInr(creditTotal.minus(debitTotal), 4)}
                    </span>
                </div>

                <div className="space-y-2.5">
                    <h3 className="text-xs font-semibold uppercase tracking-wider text-muted-foreground">
                        Journal Legs ({transaction.entries.length})
                    </h3>

                    <div className="space-y-2">
                        {transaction.entries.map((entry) => {
                            const isCredit = entry.direction === "CREDIT";
                            return (
                                <div
                                    key={entry.id}
                                    data-testid="ledger-entry-row"
                                    className="rounded-lg border border-border bg-background/60 p-3.5 flex items-center justify-between gap-3"
                                >
                                    <div className="flex items-start gap-2.5 min-w-0">
                                        <div
                                            className={`mt-0.5 rounded-md p-1.5 ${isCredit
                                                ? "bg-emerald-500/15 text-emerald-400"
                                                : "bg-red-500/15 text-red-400"
                                                }`}
                                        >
                                            {isCredit ? (
                                                <ArrowDownLeft className="h-4 w-4" />
                                            ) : (
                                                <ArrowUpRight className="h-4 w-4" />
                                            )}
                                        </div>
                                        <div className="min-w-0">
                                            <div className="flex items-center gap-2">
                                                <Badge variant={isCredit ? "success" : "destructive"}>
                                                    {entry.direction}
                                                </Badge>
                                                <span className="text-xs font-mono text-muted-foreground">
                                                    Account #{entry.accountId}
                                                </span>
                                            </div>
                                            <p className="mt-1 text-xs font-mono text-slate-200 truncate">
                                                {entry.accountNumber}
                                            </p>
                                            <p className="text-[11px] text-muted-foreground">
                                                Entry #{entry.id} • {entry.currency}
                                            </p>
                                        </div>
                                    </div>

                                    <div className="text-right shrink-0">
                                        <p
                                            className={`font-mono text-sm font-semibold ${isCredit ? "text-emerald-300" : "text-red-300"
                                                }`}
                                        >
                                            {isCredit ? "+" : "-"}
                                            {formatInr(entry.amount, 4)}
                                        </p>
                                        <p className="text-[11px] font-mono text-muted-foreground">
                                            raw: {entry.amount}
                                        </p>
                                    </div>
                                </div>
                            );
                        })}
                    </div>
                </div>

                <div className="grid grid-cols-2 gap-3 pt-2 border-t border-border text-xs">
                    <div className="rounded-lg bg-secondary/50 p-3">
                        <p className="text-muted-foreground">Total Debits</p>
                        <p className="mt-1 font-mono text-sm font-semibold text-red-300">
                            {formatInr(debitTotal, 4)}
                        </p>
                    </div>
                    <div className="rounded-lg bg-secondary/50 p-3">
                        <p className="text-muted-foreground">Total Credits</p>
                        <p className="mt-1 font-mono text-sm font-semibold text-emerald-300">
                            {formatInr(creditTotal, 4)}
                        </p>
                    </div>
                </div>
            </div>
        </div>
    );
}