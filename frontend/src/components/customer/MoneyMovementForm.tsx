import { zodResolver } from "@hookform/resolvers/zod";
import {
    AlertCircle,
    ArrowLeftRight,
    ArrowUpFromLine,
    CheckCircle2,
    Clock,
    Fingerprint,
    Loader2,
    Repeat,
} from "lucide-react";
import { useEffect, useMemo, useRef, useState } from "react";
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

const movementSchema = z
    .object({
        mode: z.enum(["transfer", "withdraw"]),
        sourceAccountId: z.string().min(1, "Select a source account"),
        destinationAccountId: z.string().trim(),
        amount: positiveMoneySchema,
        description: z.string().trim().max(255, "Description must be at most 255 characters"),
    })
    .superRefine((data, ctx) => {
        if (data.mode === "transfer") {
            const destId = Number(data.destinationAccountId);
            if (!data.destinationAccountId || !Number.isInteger(destId) || destId <= 0) {
                ctx.addIssue({
                    code: z.ZodIssueCode.custom,
                    path: ["destinationAccountId"],
                    message: "Enter a valid positive destination account ID",
                });
            } else if (data.destinationAccountId === data.sourceAccountId) {
                ctx.addIssue({
                    code: z.ZodIssueCode.custom,
                    path: ["destinationAccountId"],
                    message: "Destination account must differ from source account",
                });
            }
        }
    });

type MovementFormValues = z.infer<typeof movementSchema>;

interface LastSubmittedCall {
    mode: "transfer" | "withdraw";
    key: string;
    sourceAccountId: number;
    destinationAccountId?: number;
    amount: string;
    description?: string;
}

interface MoneyMovementFormProps {
    accounts: AccountDto[];
    selectedAccountId: number | null;
    onSuccess: (tx: TransactionDto) => void;
    onInspectTransaction: (tx: TransactionDto) => void;
}

export function MoneyMovementForm({
    accounts,
    selectedAccountId,
    onSuccess,
    onInspectTransaction,
}: MoneyMovementFormProps) {
    const activeAccounts = useMemo(
        () => accounts.filter((acc) => acc.status === "ACTIVE"),
        [accounts]
    );
    const keyManagerRef = useRef(new StableIdempotencyKeyManager());
    const [lastCall, setLastCall] = useState<LastSubmittedCall | null>(null);
    const [lastTx, setLastTx] = useState<TransactionDto | null>(null);
    const [statusBanner, setStatusBanner] = useState<{
        replayed: boolean;
        message: string;
        keyUsed: string;
    } | null>(null);
    const [apiError, setApiError] = useState<string | null>(null);
    const [retryCountdown, setRetryCountdown] = useState(0);
    const [replayingDemo, setReplayingDemo] = useState(false);

    const form = useForm<MovementFormValues>({
        resolver: zodResolver(movementSchema),
        defaultValues: {
            mode: "transfer",
            sourceAccountId: selectedAccountId ? String(selectedAccountId) : "",
            destinationAccountId: "",
            amount: "",
            description: "",
        },
    });

    const mode = form.watch("mode");
    const currentSourceId = form.watch("sourceAccountId");

    useEffect(() => {
        if (selectedAccountId !== null) {
            form.setValue("sourceAccountId", String(selectedAccountId));
        }
    }, [selectedAccountId, form]);

    useEffect(() => {
        if (activeAccounts.length === 0) {
            if (currentSourceId !== "") {
                form.setValue("sourceAccountId", "");
            }
            return;
        }
        const isValid = activeAccounts.some((acc) => String(acc.id) === currentSourceId);
        if (!isValid) {
            form.setValue("sourceAccountId", String(activeAccounts[0].id));
        }
    }, [activeAccounts, currentSourceId, form]);

    useEffect(() => {
        if (retryCountdown <= 0) {
            return;
        }
        const timer = window.setInterval(() => {
            setRetryCountdown((prev) => (prev <= 1 ? 0 : prev - 1));
        }, 1000);
        return () => window.clearInterval(timer);
    }, [retryCountdown]);

    const handleModeChange = (nextMode: "transfer" | "withdraw") => {
        form.setValue("mode", nextMode);
        form.clearErrors();
        setApiError(null);
    };

    const onSubmit = async (values: MovementFormValues) => {
        setApiError(null);
        setStatusBanner(null);

        const sourceId = Number(values.sourceAccountId);
        const normalizedAmount = toApiMoneyString(values.amount);
        const cleanDesc = values.description.trim() || undefined;

        const payload =
            values.mode === "transfer"
                ? {
                    sourceAccountId: sourceId,
                    destinationAccountId: Number(values.destinationAccountId),
                    amount: normalizedAmount,
                    description: cleanDesc,
                }
                : {
                    accountId: sourceId,
                    amount: normalizedAmount,
                    description: cleanDesc,
                };

        const idempotencyKey = keyManagerRef.current.getKeyForPayload({
            mode: values.mode,
            payload,
        });

        try {
            const result =
                values.mode === "transfer"
                    ? await ledgerApi.transfer(
                        payload as {
                            sourceAccountId: number;
                            destinationAccountId: number;
                            amount: string;
                            description?: string;
                        },
                        idempotencyKey
                    )
                    : await ledgerApi.withdraw(
                        payload as { accountId: number; amount: string; description?: string },
                        idempotencyKey
                    );

            setLastTx(result.data);
            setLastCall({
                mode: values.mode,
                key: idempotencyKey,
                sourceAccountId: sourceId,
                destinationAccountId:
                    values.mode === "transfer" ? Number(values.destinationAccountId) : undefined,
                amount: normalizedAmount,
                description: cleanDesc,
            });

            setStatusBanner({
                replayed: result.replayed,
                keyUsed: idempotencyKey,
                message: result.replayed
                    ? `Idempotent replay hit — returned existing ${result.data.referenceId} with zero double-debit.`
                    : `Committed ${result.data.type} ${result.data.referenceId} (${formatInr(normalizedAmount)}).`,
            });

            // Reset key manager so the next fresh form submission gets a brand-new UUID v4
            keyManagerRef.current.reset();
            form.setValue("amount", "");
            form.setValue("description", "");
            onSuccess(result.data);
        } catch (err) {
            const parsed = parseApiError(err);
            setApiError(parsed.message);
            if (parsed.status === 429 && parsed.retryAfterSeconds) {
                setRetryCountdown(parsed.retryAfterSeconds);
            }
            // Intentionally do NOT reset keyManagerRef on failure so retries reuse the exact same Idempotency-Key.
        }
    };

    const handleDuplicateHitDemo = async () => {
        if (!lastCall) {
            return;
        }
        setReplayingDemo(true);
        setApiError(null);
        try {
            const result =
                lastCall.mode === "transfer"
                    ? await ledgerApi.transfer(
                        {
                            sourceAccountId: lastCall.sourceAccountId,
                            destinationAccountId: lastCall.destinationAccountId!,
                            amount: lastCall.amount,
                            description: lastCall.description,
                        },
                        lastCall.key
                    )
                    : await ledgerApi.withdraw(
                        {
                            accountId: lastCall.sourceAccountId,
                            amount: lastCall.amount,
                            description: lastCall.description,
                        },
                        lastCall.key
                    );

            setLastTx(result.data);
            setStatusBanner({
                replayed: result.replayed,
                keyUsed: lastCall.key,
                message: result.replayed
                    ? `Duplicate-Hit Verified (Idempotency-Replayed: true) — same reference ${result.data.referenceId}, balance unchanged!`
                    : `Unexpected fresh execution: ${result.data.referenceId}`,
            });
            onSuccess(result.data);
        } catch (err) {
            const parsed = parseApiError(err);
            setApiError(parsed.message);
            if (parsed.status === 429 && parsed.retryAfterSeconds) {
                setRetryCountdown(parsed.retryAfterSeconds);
            }
        } finally {
            setReplayingDemo(false);
        }
    };

    const otherOwnAccounts = activeAccounts.filter(
        (acc) => String(acc.id) !== currentSourceId
    );

    return (
        <Card data-testid="transfer-form">
            <CardHeader className="pb-4">
                <div className="flex flex-wrap items-center justify-between gap-2">
                    <div>
                        <CardTitle>Move Funds</CardTitle>
                        <CardDescription>
                            Decimal-safe double-entry execution with stable retry Idempotency-Key
                        </CardDescription>
                    </div>
                    <Badge variant="default" className="font-mono text-[11px]">
                        DECIMAL(19,4)
                    </Badge>
                </div>

                <div className="grid grid-cols-2 gap-2 rounded-lg bg-secondary/70 p-1 mt-3">
                    <button
                        type="button"
                        onClick={() => handleModeChange("transfer")}
                        className={`flex items-center justify-center gap-1.5 rounded-md py-1.5 text-xs font-medium transition cursor-pointer ${mode === "transfer"
                            ? "bg-primary text-primary-foreground"
                            : "text-muted-foreground hover:text-foreground"
                            }`}
                    >
                        <ArrowLeftRight className="h-3.5 w-3.5" />
                        Transfer
                    </button>
                    <button
                        type="button"
                        onClick={() => handleModeChange("withdraw")}
                        className={`flex items-center justify-center gap-1.5 rounded-md py-1.5 text-xs font-medium transition cursor-pointer ${mode === "withdraw"
                            ? "bg-primary text-primary-foreground"
                            : "text-muted-foreground hover:text-foreground"
                            }`}
                    >
                        <ArrowUpFromLine className="h-3.5 w-3.5" />
                        Withdraw
                    </button>
                </div>
            </CardHeader>

            <CardContent className="space-y-4">
                {retryCountdown > 0 && (
                    <div
                        role="alert"
                        className="flex items-center gap-2 rounded-lg border border-amber-500/40 bg-amber-500/10 px-3 py-2 text-xs text-amber-200"
                    >
                        <Clock className="h-4 w-4 shrink-0 text-amber-400" />
                        <span>
                            Transfer rate limit hit (HTTP 429). Retry enabled in{" "}
                            <strong className="font-mono">{retryCountdown}s</strong>.
                        </span>
                    </div>
                )}

                {apiError && (
                    <div
                        role="alert"
                        className="flex items-start gap-2 rounded-lg border border-destructive/40 bg-destructive/10 px-3 py-2 text-xs text-red-200"
                    >
                        <AlertCircle className="h-4 w-4 shrink-0 text-red-400 mt-0.5" />
                        <span>{apiError}</span>
                    </div>
                )}

                {statusBanner && (
                    <div className="rounded-lg border border-emerald-500/40 bg-emerald-500/10 p-3 space-y-2 text-xs text-emerald-100">
                        <div className="flex items-start gap-2">
                            <CheckCircle2 className="h-4 w-4 shrink-0 text-emerald-400 mt-0.5" />
                            <div className="space-y-1">
                                <p>{statusBanner.message}</p>
                                <p className="font-mono text-[11px] text-emerald-300/90">
                                    Idempotency-Key: {statusBanner.keyUsed}
                                </p>
                            </div>
                        </div>
                        <div className="flex flex-wrap items-center gap-2 pt-1">
                            {lastTx && (
                                <Button
                                    size="sm"
                                    variant="outline"
                                    onClick={() => onInspectTransaction(lastTx)}
                                >
                                    Inspect DEBIT / CREDIT Legs
                                </Button>
                            )}
                            {lastCall && (
                                <Button
                                    size="sm"
                                    variant="secondary"
                                    data-testid="duplicate-hit-btn"
                                    disabled={replayingDemo || retryCountdown > 0}
                                    onClick={() => void handleDuplicateHitDemo()}
                                >
                                    {replayingDemo ? (
                                        <Loader2 className="h-3.5 w-3.5 animate-spin" />
                                    ) : (
                                        <Repeat className="h-3.5 w-3.5" />
                                    )}
                                    Duplicate-Hit Demo (Same Key)
                                </Button>
                            )}
                        </div>
                    </div>
                )}

                {activeAccounts.length === 0 ? (
                    <p className="text-xs text-muted-foreground py-3">
                        Open an ACTIVE Checking or Savings account first to initiate transfers or withdrawals.
                    </p>
                ) : (
                    <form onSubmit={form.handleSubmit(onSubmit)} className="space-y-3.5" noValidate>
                        <div className="space-y-1.5">
                            <Label htmlFor="movement-source">From Account</Label>
                            <select
                                id="movement-source"
                                className="flex h-9 w-full rounded-md border border-input bg-background px-3 py-1 text-sm text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
                                {...form.register("sourceAccountId")}
                            >
                                {activeAccounts.map((acc) => (
                                    <option key={acc.id} value={acc.id}>
                                        #{acc.id} — {acc.accountNumber} ({formatInr(acc.balance)})
                                    </option>
                                ))}
                            </select>
                            {form.formState.errors.sourceAccountId && (
                                <p className="text-xs text-red-400">
                                    {form.formState.errors.sourceAccountId.message}
                                </p>
                            )}
                        </div>

                        {mode === "transfer" && (
                            <div className="space-y-1.5">
                                <Label htmlFor="movement-dest">Destination Account ID</Label>
                                <Input
                                    id="movement-dest"
                                    inputMode="numeric"
                                    placeholder="Enter recipient Account ID (e.g. 5)"
                                    {...form.register("destinationAccountId")}
                                />
                                {otherOwnAccounts.length > 0 && (
                                    <div className="flex flex-wrap items-center gap-1.5 pt-1">
                                        <span className="text-[11px] text-muted-foreground">Quick fill:</span>
                                        {otherOwnAccounts.map((acc) => (
                                            <button
                                                key={acc.id}
                                                type="button"
                                                onClick={() => form.setValue("destinationAccountId", String(acc.id))}
                                                className="rounded border border-border bg-secondary/60 px-2 py-0.5 text-[11px] font-mono text-slate-300 hover:bg-secondary cursor-pointer"
                                            >
                                                #{acc.id} ({acc.type})
                                            </button>
                                        ))}
                                    </div>
                                )}
                                {form.formState.errors.destinationAccountId && (
                                    <p className="text-xs text-red-400">
                                        {form.formState.errors.destinationAccountId.message}
                                    </p>
                                )}
                            </div>
                        )}

                        <div className="space-y-1.5">
                            <Label htmlFor="movement-amount">Amount (INR — up to 4 decimals)</Label>
                            <Input
                                id="movement-amount"
                                data-testid="amount-input"
                                inputMode="decimal"
                                placeholder="e.g. 1250.50 or 0.0001"
                                {...form.register("amount")}
                            />
                            {form.formState.errors.amount && (
                                <p className="text-xs text-red-400">{form.formState.errors.amount.message}</p>
                            )}
                        </div>

                        <div className="space-y-1.5">
                            <Label htmlFor="movement-desc">Description (optional)</Label>
                            <Input
                                id="movement-desc"
                                placeholder={mode === "transfer" ? "Monthly rent / invoice" : "ATM withdrawal"}
                                {...form.register("description")}
                            />
                            {form.formState.errors.description && (
                                <p className="text-xs text-red-400">{form.formState.errors.description.message}</p>
                            )}
                        </div>

                        <Button
                            type="submit"
                            className="w-full"
                            data-testid="submit-movement-btn"
                            disabled={form.formState.isSubmitting || retryCountdown > 0}
                        >
                            {form.formState.isSubmitting ? (
                                <>
                                    <Loader2 className="h-4 w-4 animate-spin" />
                                    Posting Atomic Ledger Entry...
                                </>
                            ) : retryCountdown > 0 ? (
                                `Rate Limited (${retryCountdown}s)`
                            ) : mode === "transfer" ? (
                                "Execute Atomic Transfer"
                            ) : (
                                "Withdraw Funds"
                            )}
                        </Button>

                        <div className="flex items-center gap-1.5 text-[11px] text-muted-foreground">
                            <Fingerprint className="h-3.5 w-3.5 text-primary shrink-0" />
                            <span>
                                UUID v4 Idempotency-Key stays locked across retries until the payload changes.
                            </span>
                        </div>
                    </form>
                )}
            </CardContent>
        </Card>
    );
}