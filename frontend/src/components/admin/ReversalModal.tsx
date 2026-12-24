import { zodResolver } from "@hookform/resolvers/zod";
import { AlertCircle, AlertTriangle, Clock, Loader2, RotateCcw, X } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { ledgerApi, parseApiError } from "@/api/axiosClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { formatInr, StableIdempotencyKeyManager } from "@/lib/money";
import type { TransactionDto } from "@/types/ledger";

const reversalSchema = z.object({
    reason: z
        .string()
        .trim()
        .min(3, "Enter a clear audit reason (at least 3 characters)")
        .max(255, "Reason must be at most 255 characters"),
});

type ReversalFormValues = z.infer<typeof reversalSchema>;

interface ReversalModalProps {
    transaction: TransactionDto | null;
    onClose: () => void;
    onSuccess: (reversalTx: TransactionDto) => void;
}

export function ReversalModal({ transaction, onClose, onSuccess }: ReversalModalProps) {
    const keyManagerRef = useRef(new StableIdempotencyKeyManager());
    const [conflictMsg, setConflictMsg] = useState<string | null>(null);
    const [errorMsg, setErrorMsg] = useState<string | null>(null);
    const [retryCountdown, setRetryCountdown] = useState(0);

    const form = useForm<ReversalFormValues>({
        resolver: zodResolver(reversalSchema),
        defaultValues: { reason: "" },
    });

    useEffect(() => {
        keyManagerRef.current.reset();
        form.reset({ reason: "" });
        setConflictMsg(null);
        setErrorMsg(null);
        setRetryCountdown(0);
    }, [transaction?.id, form]);

    useEffect(() => {
        if (!transaction) {
            return;
        }
        const onKeyDown = (e: KeyboardEvent) => {
            if (e.key === "Escape") {
                onClose();
            }
        };
        window.addEventListener("keydown", onKeyDown);
        return () => window.removeEventListener("keydown", onKeyDown);
    }, [transaction, onClose]);

    useEffect(() => {
        if (retryCountdown <= 0) {
            return;
        }
        const timer = window.setInterval(() => {
            setRetryCountdown((prev) => (prev <= 1 ? 0 : prev - 1));
        }, 1000);
        return () => window.clearInterval(timer);
    }, [retryCountdown]);

    if (!transaction) {
        return null;
    }

    const amount = transaction.entries[0]?.amount ?? "0.0000";

    const onSubmit = async (values: ReversalFormValues) => {
        setConflictMsg(null);
        setErrorMsg(null);
        const reason = values.reason.trim();
        const key = keyManagerRef.current.getKeyForPayload({
            txId: transaction.id,
            reason,
        });

        try {
            const result = await ledgerApi.reverseTransaction(transaction.id, reason, key);
            keyManagerRef.current.reset();
            onSuccess(result.data);
        } catch (err) {
            const parsed = parseApiError(err);
            if (parsed.status === 409) {
                setConflictMsg(parsed.message);
            } else {
                setErrorMsg(parsed.message);
            }
            if (parsed.status === 429 && parsed.retryAfterSeconds) {
                setRetryCountdown(parsed.retryAfterSeconds);
            }
        }
    };

    return (
        <div
            className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 backdrop-blur-xs p-4"
            role="dialog"
            aria-modal="true"
            aria-label="Reverse Ledger Transaction"
            onClick={onClose}
        >
            <div
                className="w-full max-w-md rounded-xl border border-border bg-card p-6 shadow-2xl space-y-4"
                onClick={(e) => e.stopPropagation()}
            >
                <div className="flex items-start justify-between gap-3 border-b border-border pb-3">
                    <div className="space-y-1">
                        <div className="flex items-center gap-2">
                            <RotateCcw className="h-4 w-4 text-amber-400" />
                            <h2 className="text-base font-semibold">Reverse Transaction</h2>
                        </div>
                        <p className="text-xs text-muted-foreground">
                            Creates a compensating append-only REVERSAL transaction (original entries are never deleted)
                        </p>
                    </div>
                    <Button variant="ghost" size="icon" onClick={onClose} aria-label="Close modal">
                        <X className="h-4 w-4" />
                    </Button>
                </div>

                <div className="rounded-lg border border-border/80 bg-background/60 p-3.5 text-xs space-y-2">
                    <div className="flex items-center justify-between">
                        <span className="text-muted-foreground">Reference</span>
                        <code className="font-mono text-slate-200">{transaction.referenceId}</code>
                    </div>
                    <div className="flex items-center justify-between">
                        <span className="text-muted-foreground">Type &amp; ID</span>
                        <div className="flex items-center gap-2">
                            <Badge variant="default">{transaction.type}</Badge>
                            <span className="font-mono text-muted-foreground">#{transaction.id}</span>
                        </div>
                    </div>
                    <div className="flex items-center justify-between">
                        <span className="text-muted-foreground">Amount</span>
                        <span className="font-mono font-semibold text-foreground">{formatInr(amount, 4)}</span>
                    </div>
                </div>

                {retryCountdown > 0 && (
                    <div
                        role="alert"
                        className="flex items-center gap-2 rounded-lg border border-amber-500/40 bg-amber-500/10 px-3 py-2 text-xs text-amber-200"
                    >
                        <Clock className="h-4 w-4 text-amber-400 shrink-0" />
                        <span>
                            Rate limited (HTTP 429). Retry enabled in{" "}
                            <strong className="font-mono">{retryCountdown}s</strong>.
                        </span>
                    </div>
                )}

                {conflictMsg && (
                    <div
                        role="alert"
                        className="flex items-start gap-2 rounded-lg border border-amber-500/50 bg-amber-500/15 px-3 py-2.5 text-xs text-amber-100"
                    >
                        <AlertTriangle className="h-4 w-4 text-amber-400 shrink-0 mt-0.5" />
                        <div>
                            <p className="font-semibold">HTTP 409 Conflict — Reversal Blocked</p>
                            <p className="mt-0.5 text-amber-200/90">{conflictMsg}</p>
                        </div>
                    </div>
                )}

                {errorMsg && (
                    <div
                        role="alert"
                        className="flex items-start gap-2 rounded-lg border border-destructive/40 bg-destructive/10 px-3 py-2 text-xs text-red-200"
                    >
                        <AlertCircle className="h-4 w-4 text-red-400 shrink-0 mt-0.5" />
                        <span>{errorMsg}</span>
                    </div>
                )}

                <form onSubmit={form.handleSubmit(onSubmit)} className="space-y-4" noValidate>
                    <div className="space-y-1.5">
                        <Label htmlFor="reversal-reason">Audit Reason (required)</Label>
                        <Input
                            id="reversal-reason"
                            placeholder="e.g. Customer dispute #402 verified — mistaken transfer"
                            {...form.register("reason")}
                        />
                        {form.formState.errors.reason && (
                            <p className="text-xs text-red-400">{form.formState.errors.reason.message}</p>
                        )}
                    </div>

                    <div className="flex items-center justify-end gap-2 pt-2 border-t border-border">
                        <Button variant="outline" onClick={onClose}>
                            Cancel
                        </Button>
                        <Button
                            type="submit"
                            variant="destructive"
                            disabled={form.formState.isSubmitting || retryCountdown > 0}
                        >
                            {form.formState.isSubmitting ? (
                                <>
                                    <Loader2 className="h-4 w-4 animate-spin" />
                                    Posting Reversal...
                                </>
                            ) : retryCountdown > 0 ? (
                                `Locked (${retryCountdown}s)`
                            ) : (
                                "Confirm Compensating Reversal"
                            )}
                        </Button>
                    </div>
                </form>
            </div>
        </div>
    );
}