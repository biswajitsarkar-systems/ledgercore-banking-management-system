import { zodResolver } from "@hookform/resolvers/zod";
import {
    AlertCircle,
    ArrowDownToLine,
    CheckCircle2,
    Clock,
    Fingerprint,
    Loader2,
    Repeat,
} from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { ledgerApi, parseApiError } from "@/api/axiosClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import {
    formatInr,
    positiveMoneySchema,
    StableIdempotencyKeyManager,
    toApiMoneyString,
} from "@/lib/money";
import type { AccountDto, TransactionDto } from "@/types/ledger";

const depositSchema = z.object({
    accountId: z.string().min(1, "Select an active customer account"),
    amount: positiveMoneySchema,
    description: z.string().trim().max(255, "Description must be at most 255 characters"),
});

type DepositFormValues = z.infer<typeof depositSchema>;

interface LastDepositCall {
    accountId: number;
    amount: string;
    description?: string;
    key: string;
}

interface AdminDepositCardProps {
    accounts: AccountDto[];
    onSuccess: (tx: TransactionDto) => void;
    onInspectTransaction: (tx: TransactionDto) => void;
}

export function AdminDepositCard({
    accounts,
    onSuccess,
    onInspectTransaction,
}: AdminDepositCardProps) {
    const activeAccounts = accounts.filter((acc) => acc.status === "ACTIVE");
    const keyManagerRef = useRef(new StableIdempotencyKeyManager());
    const [lastCall, setLastCall] = useState<LastDepositCall | null>(null);
    const [lastTx, setLastTx] = useState<TransactionDto | null>(null);
    const [statusMsg, setStatusMsg] = useState<string | null>(null);
    const [errorMsg, setErrorMsg] = useState<string | null>(null);
    const [retryCountdown, setRetryCountdown] = useState(0);
    const [replaying, setReplaying] = useState(false);

    const form = useForm<DepositFormValues>({
        resolver: zodResolver(depositSchema),
        defaultValues: {
            accountId: "",
            amount: "",
            description: "",
        },
    });

    const selectedId = form.watch("accountId");

    useEffect(() => {
        if (!selectedId && activeAccounts.length > 0) {
            form.setValue("accountId", String(activeAccounts[0].id));
        }
    }, [activeAccounts, selectedId, form]);

    useEffect(() => {
        if (retryCountdown <= 0) {
            return;
        }
        const timer = window.setInterval(() => {
            setRetryCountdown((prev) => (prev <= 1 ? 0 : prev - 1));
        }, 1000);
        return () => window.clearInterval(timer);
    }, [retryCountdown]);

    const onSubmit = async (values: DepositFormValues) => {
        setErrorMsg(null);
        setStatusMsg(null);

        const payload = {
            accountId: Number(values.accountId),
            amount: toApiMoneyString(values.amount),
            description: values.description.trim() || undefined,
        };
        const key = keyManagerRef.current.getKeyForPayload(payload);

        try {
            const result = await ledgerApi.deposit(payload, key);
            setLastTx(result.data);
            setLastCall({ ...payload, key });
            setStatusMsg(
                result.replayed
                    ? `Idempotent replay returned ${result.data.referenceId} without double-credit.`
                    : `Deposited ${formatInr(payload.amount)} into Account #${payload.accountId} (${result.data.referenceId}).`
            );
            keyManagerRef.current.reset();
            form.setValue("amount", "");
            form.setValue("description", "");
            onSuccess(result.data);
        } catch (err) {
            const parsed = parseApiError(err);
            setErrorMsg(parsed.message);
            if (parsed.status === 429 && parsed.retryAfterSeconds) {
                setRetryCountdown(parsed.retryAfterSeconds);
            }
        }
    };

    const handleDuplicateHit = async () => {
        if (!lastCall) {
            return;
        }
        setReplaying(true);
        setErrorMsg(null);
        try {
            const result = await ledgerApi.deposit(
                {
                    accountId: lastCall.accountId,
                    amount: lastCall.amount,
                    description: lastCall.description,
                },
                lastCall.key
            );
            setLastTx(result.data);
            setStatusMsg(
                result.replayed
                    ? `Duplicate-Hit Verified (Idempotency-Replayed: true) — ${result.data.referenceId}, zero extra credit.`
                    : `Fresh deposit executed: ${result.data.referenceId}`
            );
            onSuccess(result.data);
        } catch (err) {
            const parsed = parseApiError(err);
            setErrorMsg(parsed.message);
            if (parsed.status === 429 && parsed.retryAfterSeconds) {
                setRetryCountdown(parsed.retryAfterSeconds);
            }
        } finally {
            setReplaying(false);
        }
    };

    return (
        <Card>
            <CardHeader className="pb-3">
                <div className="flex items-center justify-between gap-2">
                    <div className="flex items-center gap-2">
                        <ArrowDownToLine className="h-4 w-4 text-emerald-400" />
                        <CardTitle>Admin Cash-In Deposit</CardTitle>
                    </div>
                    <Badge variant="success">SYSTEM_CASH → CUSTOMER</Badge>
                </div>
                <CardDescription>
                    Debits SYSTEM_CASH and credits the target customer account atomically
                </CardDescription>
            </CardHeader>

            <CardContent className="space-y-4">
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

                {errorMsg && (
                    <div
                        role="alert"
                        className="flex items-start gap-2 rounded-lg border border-destructive/40 bg-destructive/10 px-3 py-2 text-xs text-red-200"
                    >
                        <AlertCircle className="h-4 w-4 text-red-400 shrink-0 mt-0.5" />
                        <span>{errorMsg}</span>
                    </div>
                )}

                {statusMsg && (
                    <div className="rounded-lg border border-emerald-500/40 bg-emerald-500/10 p-3 space-y-2 text-xs text-emerald-100">
                        <div className="flex items-start gap-2">
                            <CheckCircle2 className="h-4 w-4 text-emerald-400 shrink-0 mt-0.5" />
                            <span>{statusMsg}</span>
                        </div>
                        <div className="flex flex-wrap gap-2">
                            {lastTx && (
                                <Button size="sm" variant="outline" onClick={() => onInspectTransaction(lastTx)}>
                                    Inspect Legs
                                </Button>
                            )}
                            {lastCall && (
                                <Button
                                    size="sm"
                                    variant="secondary"
                                    disabled={replaying || retryCountdown > 0}
                                    onClick={() => void handleDuplicateHit()}
                                >
                                    {replaying ? (
                                        <Loader2 className="h-3.5 w-3.5 animate-spin" />
                                    ) : (
                                        <Repeat className="h-3.5 w-3.5" />
                                    )}
                                    Duplicate-Hit Demo
                                </Button>
                            )}
                        </div>
                    </div>
                )}

                {activeAccounts.length === 0 ? (
                    <p className="text-xs text-muted-foreground py-2">
                        No ACTIVE customer accounts available for cash-in deposit.
                    </p>
                ) : (
                    <form onSubmit={form.handleSubmit(onSubmit)} className="space-y-3.5" noValidate>
                        <div className="space-y-1.5">
                            <Label htmlFor="admin-deposit-account">Target Customer Account</Label>
                            <select
                                id="admin-deposit-account"
                                className="flex h-9 w-full rounded-md border border-input bg-background px-3 py-1 text-sm text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
                                {...form.register("accountId")}
                            >
                                {activeAccounts.map((acc) => (
                                    <option key={acc.id} value={acc.id}>
                                        #{acc.id} — {acc.accountNumber} ({acc.type} • {formatInr(acc.balance)})
                                    </option>
                                ))}
                            </select>
                            {form.formState.errors.accountId && (
                                <p className="text-xs text-red-400">{form.formState.errors.accountId.message}</p>
                            )}
                        </div>

                        <div className="grid gap-3 sm:grid-cols-2">
                            <div className="space-y-1.5">
                                <Label htmlFor="admin-deposit-amount">Amount (INR)</Label>
                                <Input
                                    id="admin-deposit-amount"
                                    inputMode="decimal"
                                    placeholder="e.g. 25000.00"
                                    {...form.register("amount")}
                                />
                                {form.formState.errors.amount && (
                                    <p className="text-xs text-red-400">{form.formState.errors.amount.message}</p>
                                )}
                            </div>

                            <div className="space-y-1.5">
                                <Label htmlFor="admin-deposit-desc">Description</Label>
                                <Input
                                    id="admin-deposit-desc"
                                    placeholder="Teller cash deposit / opening credit"
                                    {...form.register("description")}
                                />
                                {form.formState.errors.description && (
                                    <p className="text-xs text-red-400">
                                        {form.formState.errors.description.message}
                                    </p>
                                )}
                            </div>
                        </div>

                        <Button
                            type="submit"
                            className="w-full"
                            disabled={form.formState.isSubmitting || retryCountdown > 0}
                        >
                            {form.formState.isSubmitting ? (
                                <>
                                    <Loader2 className="h-4 w-4 animate-spin" />
                                    Posting Cash-In Deposit...
                                </>
                            ) : retryCountdown > 0 ? (
                                `Rate Limited (${retryCountdown}s)`
                            ) : (
                                "Credit Customer Account"
                            )}
                        </Button>

                        <div className="flex items-center gap-1.5 text-[11px] text-muted-foreground">
                            <Fingerprint className="h-3.5 w-3.5 text-primary shrink-0" />
                            <span>Protected by Idempotency-Key &amp; InnoDB sorted row locking.</span>
                        </div>
                    </form>
                )}
            </CardContent>
        </Card>
    );
}