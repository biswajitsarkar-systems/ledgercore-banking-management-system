import { useQuery } from "@tanstack/react-query";
import {
    createColumnHelper,
    flexRender,
    getCoreRowModel,
    useReactTable,
} from "@tanstack/react-table";
import {
    ArrowUpDown,
    ChevronLeft,
    ChevronRight,
    Eye,
    Filter,
    Loader2,
    RotateCcw,
    Search,
} from "lucide-react";
import { useEffect, useMemo, useState } from "react";
import { ledgerApi, parseApiError } from "@/api/axiosClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { formatInr } from "@/lib/money";
import type { AccountDto, TransactionDto, TransactionType } from "@/types/ledger";

interface TransactionHistoryTableProps {
    accounts: AccountDto[];
    selectedAccountId: number | null;
    onSelectTransaction: (tx: TransactionDto) => void;
}

const columnHelper = createColumnHelper<TransactionDto>();

export function TransactionHistoryTable({
    accounts,
    selectedAccountId,
    onSelectTransaction,
}: TransactionHistoryTableProps) {
    const [searchInput, setSearchInput] = useState("");
    const [debouncedQuery, setDebouncedQuery] = useState("");
    const [typeFilter, setTypeFilter] = useState<TransactionType | "">("");
    const [accountFilter, setAccountFilter] = useState<string>("");
    const [minAmount, setMinAmount] = useState("");
    const [maxAmount, setMaxAmount] = useState("");
    const [fromDate, setFromDate] = useState("");
    const [toDate, setToDate] = useState("");
    const [sortBy, setSortBy] = useState<"createdAt" | "referenceId">("createdAt");
    const [sortDir, setSortDir] = useState<"desc" | "asc">("desc");
    const [page, setPage] = useState(0);
    const [size, setSize] = useState(10);

    useEffect(() => {
        setAccountFilter(selectedAccountId !== null ? String(selectedAccountId) : "");
        setPage(0);
    }, [selectedAccountId]);

    useEffect(() => {
        const timer = window.setTimeout(() => {
            setDebouncedQuery(searchInput.trim());
            setPage(0);
        }, 300);
        return () => window.clearTimeout(timer);
    }, [searchInput]);

    const queryParams = useMemo(
        () => ({
            q: debouncedQuery || undefined,
            type: typeFilter || undefined,
            accountId: accountFilter ? Number(accountFilter) : undefined,
            from: fromDate ? new Date(`${fromDate}T00:00:00+05:30`).toISOString() : undefined,
            to: toDate ? new Date(`${toDate}T23:59:59.999+05:30`).toISOString() : undefined,
            minAmount: minAmount.trim() || undefined,
            maxAmount: maxAmount.trim() || undefined,
            page,
            size,
            sortBy,
            sortDir,
        }),
        [debouncedQuery, typeFilter, accountFilter, fromDate, toDate, minAmount, maxAmount, page, size, sortBy, sortDir]
    );

    const { data, isLoading, isFetching, error, refetch } = useQuery({
        queryKey: ["transactions", queryParams],
        queryFn: () => ledgerApi.searchTransactions(queryParams),
    });

    const rows = useMemo(() => data?.content ?? [], [data]);

    const columns = useMemo(
        () => [
            columnHelper.accessor("referenceId", {
                header: "Reference",
                cell: (info) => (
                    <span className="font-mono text-xs text-slate-200">{info.getValue()}</span>
                ),
            }),
            columnHelper.accessor("type", {
                header: "Type",
                cell: (info) => {
                    const val = info.getValue();
                    const variant =
                        val === "DEPOSIT"
                            ? "success"
                            : val === "REVERSAL"
                                ? "warning"
                                : val === "WITHDRAWAL"
                                    ? "destructive"
                                    : "default";
                    return <Badge variant={variant}>{val}</Badge>;
                },
            }),
            columnHelper.display({
                id: "amount",
                header: "Amount (INR)",
                cell: ({ row }) => {
                    const legAmount = row.original.entries[0]?.amount ?? "0.0000";
                    return (
                        <span className="font-mono text-xs font-semibold text-foreground">
                            {formatInr(legAmount)}
                        </span>
                    );
                },
            }),
            columnHelper.accessor("description", {
                header: "Description",
                cell: (info) => (
                    <span className="text-xs text-slate-300 max-w-[200px] truncate block">
                        {info.getValue() || "—"}
                    </span>
                ),
            }),
            columnHelper.accessor("createdAt", {
                header: "Timestamp (IST)",
                cell: (info) => (
                    <span className="font-mono text-[11px] text-muted-foreground whitespace-nowrap">
                        {new Date(info.getValue()).toLocaleString("en-IN", {
                            timeZone: "Asia/Kolkata",
                            dateStyle: "short",
                            timeStyle: "short",
                        })}
                    </span>
                ),
            }),
            columnHelper.display({
                id: "inspect",
                header: "",
                cell: ({ row }) => (
                    <Button
                        size="sm"
                        variant="ghost"
                        data-testid={`inspect-tx-${row.original.id}`}
                        onClick={(e) => {
                            e.stopPropagation();
                            onSelectTransaction(row.original);
                        }}
                    >
                        <Eye className="h-3.5 w-3.5" />
                        Legs
                    </Button>
                ),
            }),
        ],
        [onSelectTransaction]
    );

    const table = useReactTable({
        data: rows,
        columns,
        getCoreRowModel: getCoreRowModel(),
        manualPagination: true,
        manualSorting: true,
        pageCount: data?.totalPages ?? 0,
    });

    const handleResetFilters = () => {
        setSearchInput("");
        setDebouncedQuery("");
        setTypeFilter("");
        setAccountFilter("");
        setMinAmount("");
        setMaxAmount("");
        setFromDate("");
        setToDate("");
        setSortBy("createdAt");
        setSortDir("desc");
        setPage(0);
    };

    const toggleSort = (field: "createdAt" | "referenceId") => {
        if (sortBy === field) {
            setSortDir((prev) => (prev === "desc" ? "asc" : "desc"));
        } else {
            setSortBy(field);
            setSortDir("desc");
        }
        setPage(0);
    };

    return (
        <Card>
            <CardHeader className="pb-4">
                <div className="flex flex-wrap items-center justify-between gap-3">
                    <div>
                        <CardTitle>Transaction History &amp; Ledger Audit</CardTitle>
                        <CardDescription>
                            Server-side paginated search across double-entry transactions — click any row to inspect DEBIT/CREDIT legs
                        </CardDescription>
                    </div>
                    <div className="flex items-center gap-2">
                        {isFetching && <Loader2 className="h-4 w-4 animate-spin text-primary" />}
                        <Button size="sm" variant="outline" onClick={() => void refetch()}>
                            Refresh
                        </Button>
                    </div>
                </div>

                <div className="grid gap-2.5 pt-3 sm:grid-cols-2 lg:grid-cols-6">
                    <div className="relative lg:col-span-2">
                        <Search className="h-3.5 w-3.5 text-muted-foreground absolute left-3 top-2.5" />
                        <Input
                            className="pl-8"
                            placeholder="Search reference, description, account..."
                            value={searchInput}
                            onChange={(e) => setSearchInput(e.target.value)}
                        />
                    </div>

                    <select
                        aria-label="Filter by transaction type"
                        className="h-9 rounded-md border border-input bg-background px-2.5 text-xs text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
                        value={typeFilter}
                        onChange={(e) => {
                            setTypeFilter(e.target.value as TransactionType | "");
                            setPage(0);
                        }}
                    >
                        <option value="">All Types</option>
                        <option value="TRANSFER">TRANSFER</option>
                        <option value="DEPOSIT">DEPOSIT</option>
                        <option value="WITHDRAWAL">WITHDRAWAL</option>
                        <option value="REVERSAL">REVERSAL</option>
                    </select>

                    <select
                        aria-label="Filter by account"
                        className="h-9 rounded-md border border-input bg-background px-2.5 text-xs text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
                        value={accountFilter}
                        onChange={(e) => {
                            setAccountFilter(e.target.value);
                            setPage(0);
                        }}
                    >
                        <option value="">All My Accounts</option>
                        {accounts.map((acc) => (
                            <option key={acc.id} value={acc.id}>
                                #{acc.id} • {acc.type}
                            </option>
                        ))}
                    </select>

                    <Input
                        inputMode="decimal"
                        placeholder="Min INR"
                        value={minAmount}
                        onChange={(e) => {
                            setMinAmount(e.target.value);
                            setPage(0);
                        }}
                    />

                    <div className="flex items-center gap-1.5">
                        <Input
                            inputMode="decimal"
                            placeholder="Max INR"
                            value={maxAmount}
                            onChange={(e) => {
                                setMaxAmount(e.target.value);
                                setPage(0);
                            }}
                        />
                        <Button
                            size="icon"
                            variant="ghost"
                            title="Reset filters"
                            onClick={handleResetFilters}
                        >
                            <RotateCcw className="h-3.5 w-3.5" />
                        </Button>
                    </div>
                </div>

                <div className="flex flex-wrap items-center gap-2.5 pt-2">
                    <div className="flex items-center gap-1.5 text-xs text-muted-foreground">
                        <label htmlFor="tx-from-date" className="whitespace-nowrap">
                            From (IST):
                        </label>
                        <Input
                            id="tx-from-date"
                            type="date"
                            aria-label="Filter from date"
                            className="h-8 w-auto text-xs"
                            value={fromDate}
                            onChange={(e) => {
                                setFromDate(e.target.value);
                                setPage(0);
                            }}
                        />
                    </div>
                    <div className="flex items-center gap-1.5 text-xs text-muted-foreground">
                        <label htmlFor="tx-to-date" className="whitespace-nowrap">
                            To (IST):
                        </label>
                        <Input
                            id="tx-to-date"
                            type="date"
                            aria-label="Filter to date"
                            className="h-8 w-auto text-xs"
                            value={toDate}
                            onChange={(e) => {
                                setToDate(e.target.value);
                                setPage(0);
                            }}
                        />
                    </div>
                </div>

                <div className="flex flex-wrap items-center justify-between gap-2 pt-2 text-xs text-muted-foreground">
                    <div className="flex items-center gap-2">
                        <Filter className="h-3.5 w-3.5" />
                        <button
                            type="button"
                            onClick={() => toggleSort("createdAt")}
                            className={`inline-flex items-center gap-1 hover:text-foreground cursor-pointer ${sortBy === "createdAt" ? "text-primary font-medium" : ""
                                }`}
                        >
                            Date
                            <ArrowUpDown className="h-3 w-3" />
                            {sortBy === "createdAt" ? `(${sortDir})` : ""}
                        </button>
                        <span>•</span>
                        <button
                            type="button"
                            onClick={() => toggleSort("referenceId")}
                            className={`inline-flex items-center gap-1 hover:text-foreground cursor-pointer ${sortBy === "referenceId" ? "text-primary font-medium" : ""
                                }`}
                        >
                            Reference
                            <ArrowUpDown className="h-3 w-3" />
                            {sortBy === "referenceId" ? `(${sortDir})` : ""}
                        </button>
                    </div>

                    <div className="flex items-center gap-2">
                        <span>Rows:</span>
                        <select
                            aria-label="Page size"
                            className="h-7 rounded border border-input bg-background px-1.5 text-xs text-foreground"
                            value={size}
                            onChange={(e) => {
                                setSize(Number(e.target.value));
                                setPage(0);
                            }}
                        >
                            <option value={10}>10</option>
                            <option value={20}>20</option>
                            <option value={50}>50</option>
                        </select>
                    </div>
                </div>
            </CardHeader>

            <CardContent className="space-y-4">
                {error && (
                    <div
                        role="alert"
                        className="rounded-lg border border-destructive/40 bg-destructive/10 px-3 py-2 text-xs text-red-200"
                    >
                        {parseApiError(error).message}
                    </div>
                )}

                <div className="overflow-x-auto rounded-lg border border-border">
                    <table className="w-full text-left border-collapse">
                        <thead className="bg-secondary/50 text-[11px] uppercase tracking-wider text-muted-foreground">
                            {table.getHeaderGroups().map((headerGroup) => (
                                <tr key={headerGroup.id}>
                                    {headerGroup.headers.map((header) => (
                                        <th key={header.id} className="px-3.5 py-2.5 font-semibold">
                                            {header.isPlaceholder
                                                ? null
                                                : flexRender(header.column.columnDef.header, header.getContext())}
                                        </th>
                                    ))}
                                </tr>
                            ))}
                        </thead>
                        <tbody className="divide-y divide-border/70">
                            {isLoading ? (
                                <tr>
                                    <td colSpan={columns.length} className="px-4 py-8 text-center text-xs text-muted-foreground">
                                        <Loader2 className="h-4 w-4 animate-spin inline mr-2" />
                                        Loading transactions...
                                    </td>
                                </tr>
                            ) : table.getRowModel().rows.length === 0 ? (
                                <tr>
                                    <td colSpan={columns.length} className="px-4 py-8 text-center text-xs text-muted-foreground">
                                        No transactions match the current filter criteria.
                                    </td>
                                </tr>
                            ) : (
                                table.getRowModel().rows.map((row) => (
                                    <tr
                                        key={row.id}
                                        data-testid="transaction-row"
                                        onClick={() => onSelectTransaction(row.original)}
                                        className="hover:bg-secondary/40 transition-colors cursor-pointer"
                                    >
                                        {row.getVisibleCells().map((cell) => (
                                            <td key={cell.id} className="px-3.5 py-2.5">
                                                {flexRender(cell.column.columnDef.cell, cell.getContext())}
                                            </td>
                                        ))}
                                    </tr>
                                ))
                            )}
                        </tbody>
                    </table>
                </div>

                <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-muted-foreground">
                    <span>
                        Showing{" "}
                        <strong className="text-foreground">
                            {data ? `${rows.length} of ${data.totalElements}` : "0"}
                        </strong>{" "}
                        transaction(s) • Page{" "}
                        <strong className="text-foreground">{(data?.page ?? 0) + 1}</strong> of{" "}
                        <strong className="text-foreground">{Math.max(1, data?.totalPages ?? 1)}</strong>
                    </span>

                    <div className="flex items-center gap-2">
                        <Button
                            size="sm"
                            variant="outline"
                            disabled={page <= 0 || isFetching}
                            onClick={() => setPage((p) => Math.max(0, p - 1))}
                        >
                            <ChevronLeft className="h-3.5 w-3.5" />
                            Prev
                        </Button>
                        <Button
                            size="sm"
                            variant="outline"
                            disabled={!data || data.last || isFetching}
                            onClick={() => setPage((p) => p + 1)}
                        >
                            Next
                            <ChevronRight className="h-3.5 w-3.5" />
                        </Button>
                    </div>
                </div>
            </CardContent>
        </Card>
    );
}