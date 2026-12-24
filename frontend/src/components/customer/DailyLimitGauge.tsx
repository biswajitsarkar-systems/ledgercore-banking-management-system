import { Clock, Gauge, ShieldCheck } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { formatInr } from "@/lib/money";
import type { DashboardStatsDto } from "@/types/ledger";

interface DailyLimitGaugeProps {
    stats: DashboardStatsDto | undefined;
    selectedAccountId: number | null;
    isLoading: boolean;
}

export function DailyLimitGauge({ stats, selectedAccountId, isLoading }: DailyLimitGaugeProps) {
    const selectedSummary =
        selectedAccountId !== null
            ? stats?.accounts.find((acc) => acc.accountId === selectedAccountId) ?? null
            : null;

    const limit = selectedSummary ? selectedSummary.dailyLimit : stats?.totalDailyLimit ?? "0.0000";
    const used = selectedSummary ? selectedSummary.dailyLimitUsed : stats?.totalDailyLimitUsed ?? "0.0000";
    const remaining = selectedSummary
        ? selectedSummary.dailyLimitRemaining
        : stats?.totalDailyLimitRemaining ?? "0.0000";
    const rawPct = selectedSummary
        ? selectedSummary.utilizationPercent
        : stats?.dailyLimitUtilizationPercent ?? 0;
    const pct = Math.min(100, Math.max(0, rawPct));

    const barColor =
        pct >= 90 ? "bg-red-500" : pct >= 70 ? "bg-amber-500" : "bg-emerald-500";

    return (
        <Card>
            <CardHeader className="pb-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex items-center gap-2">
                        <Gauge className="h-4 w-4 text-primary" />
                        <CardTitle>Daily Outbound Limit Gauge</CardTitle>
                    </div>
                    <Badge variant="outline" className="gap-1 font-mono text-[11px]">
                        <Clock className="h-3 w-3" />
                        {stats ? `${stats.businessDate} (${stats.businessTimezone})` : "Asia/Kolkata"}
                    </Badge>
                </div>
                <CardDescription>
                    {selectedSummary
                        ? `Scoped to ${selectedSummary.accountNumber} (${selectedSummary.type}) — transfers & withdrawals only`
                        : "Aggregate across all ACTIVE customer accounts — resets 00:00 IST"}
                </CardDescription>
            </CardHeader>

            <CardContent className="space-y-3.5">
                {isLoading ? (
                    <div className="h-16 rounded-lg bg-secondary/40 animate-pulse" />
                ) : (
                    <>
                        <div className="flex items-baseline justify-between gap-2">
                            <div>
                                <p className="text-xs text-muted-foreground">Used Today</p>
                                <p className="font-mono text-lg font-bold text-foreground">{formatInr(used)}</p>
                            </div>
                            <div className="text-right">
                                <p className="text-xs text-muted-foreground">Remaining Today</p>
                                <p className="font-mono text-lg font-bold text-emerald-300">
                                    {formatInr(remaining)}
                                </p>
                            </div>
                        </div>

                        <div className="space-y-1.5">
                            <div className="h-2.5 w-full overflow-hidden rounded-full bg-secondary">
                                <div
                                    className={`h-full rounded-full transition-all duration-300 ${barColor}`}
                                    style={{ width: `${pct}%` }}
                                />
                            </div>
                            <div className="flex items-center justify-between text-xs text-muted-foreground">
                                <span className="flex items-center gap-1">
                                    <ShieldCheck className="h-3.5 w-3.5 text-primary" />
                                    Utilization: <strong className="font-mono text-foreground">{pct.toFixed(1)}%</strong>
                                </span>
                                <span className="font-mono">Cap: {formatInr(limit)}</span>
                            </div>
                        </div>
                    </>
                )}
            </CardContent>
        </Card>
    );
}