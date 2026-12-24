import { BarChart3, Loader2, TrendingDown, TrendingUp } from "lucide-react";
import {
    Bar,
    BarChart,
    CartesianGrid,
    Legend,
    ResponsiveContainer,
    Tooltip,
    XAxis,
    YAxis,
} from "recharts";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { formatInr, toDecimal } from "@/lib/money";
import type { DashboardStatsDto } from "@/types/ledger";

interface CashflowChartCardProps {
    stats: DashboardStatsDto | undefined;
    days: number;
    onDaysChange: (days: number) => void;
    isLoading: boolean;
}

interface ChartRow {
    date: string;
    shortDate: string;
    inflowNum: number;
    outflowNum: number;
    inflowRaw: string;
    outflowRaw: string;
    netRaw: string;
}

interface CashflowTooltipProps {
    active?: boolean;
    payload?: ReadonlyArray<{ payload: ChartRow }>;
}

function CashflowTooltip({ active, payload }: CashflowTooltipProps) {
    if (!active || !payload || payload.length === 0) {
        return null;
    }
    const row = payload[0].payload;
    return (
        <div className="rounded-lg border border-border bg-card/95 p-3 shadow-xl text-xs space-y-1.5">
            <p className="font-mono font-semibold text-foreground">{row.date} (IST)</p>
            <div className="flex items-center justify-between gap-4">
                <span className="text-emerald-300">Inflow (CREDIT)</span>
                <span className="font-mono font-semibold text-emerald-300">{formatInr(row.inflowRaw)}</span>
            </div>
            <div className="flex items-center justify-between gap-4">
                <span className="text-red-300">Outflow (DEBIT)</span>
                <span className="font-mono font-semibold text-red-300">{formatInr(row.outflowRaw)}</span>
            </div>
            <div className="flex items-center justify-between gap-4 border-t border-border/70 pt-1">
                <span className="text-muted-foreground">Net</span>
                <span className="font-mono font-semibold text-foreground">{formatInr(row.netRaw)}</span>
            </div>
        </div>
    );
}

export function CashflowChartCard({
    stats,
    days,
    onDaysChange,
    isLoading,
}: CashflowChartCardProps) {
    const chartData: ChartRow[] = (stats?.cashflowSeries ?? []).map((point) => ({
        date: point.date,
        shortDate: point.date.slice(5),
        inflowNum: toDecimal(point.inflow).toNumber(),
        outflowNum: toDecimal(point.outflow).toNumber(),
        inflowRaw: point.inflow,
        outflowRaw: point.outflow,
        netRaw: point.net,
    }));

    return (
        <Card>
            <CardHeader className="pb-3">
                <div className="flex flex-wrap items-center justify-between gap-3">
                    <div>
                        <div className="flex items-center gap-2">
                            <BarChart3 className="h-4 w-4 text-primary" />
                            <CardTitle>Platform Cashflow Telemetry</CardTitle>
                            <Badge variant="outline" className="font-mono text-[11px]">
                                {stats?.businessTimezone ?? "Asia/Kolkata"}
                            </Badge>
                        </div>
                        <CardDescription className="mt-1">
                            Daily customer-account CREDIT (Inflow) vs DEBIT (Outflow) across all customer accounts
                        </CardDescription>
                    </div>

                    <div className="flex items-center gap-1.5">
                        {[7, 14, 30].map((windowDays) => (
                            <Button
                                key={windowDays}
                                size="sm"
                                variant={days === windowDays ? "default" : "secondary"}
                                onClick={() => onDaysChange(windowDays)}
                            >
                                {windowDays}D
                            </Button>
                        ))}
                    </div>
                </div>

                <div className="grid gap-3 pt-3 sm:grid-cols-3">
                    <div className="rounded-lg border border-border/70 bg-background/50 p-3">
                        <p className="text-[11px] text-muted-foreground flex items-center gap-1">
                            <TrendingUp className="h-3.5 w-3.5 text-emerald-400" />
                            {days}-Day Inflow
                        </p>
                        <p className="mt-1 font-mono text-base font-bold text-emerald-300">
                            {stats ? formatInr(stats.periodInflow) : "₹0.00"}
                        </p>
                    </div>
                    <div className="rounded-lg border border-border/70 bg-background/50 p-3">
                        <p className="text-[11px] text-muted-foreground flex items-center gap-1">
                            <TrendingDown className="h-3.5 w-3.5 text-red-400" />
                            {days}-Day Outflow
                        </p>
                        <p className="mt-1 font-mono text-base font-bold text-red-300">
                            {stats ? formatInr(stats.periodOutflow) : "₹0.00"}
                        </p>
                    </div>
                    <div className="rounded-lg border border-border/70 bg-background/50 p-3">
                        <p className="text-[11px] text-muted-foreground">Net Platform Flow</p>
                        <p className="mt-1 font-mono text-base font-bold text-foreground">
                            {stats ? formatInr(stats.periodNetCashflow) : "₹0.00"}
                        </p>
                    </div>
                </div>
            </CardHeader>

            <CardContent>
                {isLoading ? (
                    <div className="h-64 flex items-center justify-center text-xs text-muted-foreground gap-2">
                        <Loader2 className="h-4 w-4 animate-spin text-primary" />
                        Loading cashflow telemetry...
                    </div>
                ) : (
                    <div className="h-64 w-full">
                        <ResponsiveContainer width="100%" height="100%">
                            <BarChart data={chartData} margin={{ top: 8, right: 12, left: 0, bottom: 0 }}>
                                <CartesianGrid strokeDasharray="3 3" stroke="#1f2937" />
                                <XAxis
                                    dataKey="shortDate"
                                    stroke="#94a3b8"
                                    fontSize={11}
                                    tickLine={false}
                                />
                                <YAxis
                                    stroke="#94a3b8"
                                    fontSize={11}
                                    tickLine={false}
                                    tickFormatter={(val: number) => `₹${val}`}
                                />
                                <Tooltip
                                    cursor={{ fill: "rgba(59, 130, 246, 0.08)" }}
                                    content={(props) => (
                                        <CashflowTooltip
                                            active={props.active}
                                            payload={props.payload as ReadonlyArray<{ payload: ChartRow }> | undefined}
                                        />
                                    )}
                                />
                                <Legend wrapperStyle={{ fontSize: "12px" }} />
                                <Bar dataKey="inflowNum" name="Inflow (INR)" fill="#10b981" radius={[4, 4, 0, 0]} />
                                <Bar dataKey="outflowNum" name="Outflow (INR)" fill="#ef4444" radius={[4, 4, 0, 0]} />
                            </BarChart>
                        </ResponsiveContainer>
                    </div>
                )}
            </CardContent>
        </Card>
    );
}