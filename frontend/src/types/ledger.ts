export type UserRole = "CUSTOMER" | "ADMIN";
export type AccountType = "CHECKING" | "SAVINGS" | "SYSTEM_CASH";
export type AccountStatus = "ACTIVE" | "FROZEN" | "CLOSED";
export type TransactionType = "TRANSFER" | "DEPOSIT" | "WITHDRAWAL" | "REVERSAL";
export type EntryDirection = "DEBIT" | "CREDIT";

export interface ProblemDetail {
    type?: string;
    title?: string;
    status?: number;
    detail?: string;
    instance?: string;
    timestamp?: string;
    correlationId?: string;
    retryAfterSeconds?: number;
    errors?: Record<string, string>;
}

export interface UserProfile {
    id: number;
    username: string;
    email: string;
    fullName: string;
    role: UserRole;
    createdAt: string;
    updatedAt: string;
}

export interface AuthTokenResponse {
    accessToken: string;
    tokenType: string;
    expiresIn: number;
    user: UserProfile;
}

export interface AccountDto {
    id: number;
    accountNumber: string;
    ownerUserId: number;
    type: AccountType;
    currency: string;
    status: AccountStatus;
    balance: string;
    dailyLimit: string;
    createdAt: string;
    updatedAt: string;
}

export interface LedgerEntryDto {
    id: number;
    accountId: number;
    accountNumber: string;
    direction: EntryDirection;
    amount: string;
    currency: string;
    createdAt: string;
}

export interface TransactionDto {
    id: number;
    referenceId: string;
    type: TransactionType;
    reversesTransactionId: number | null;
    initiatedByUserId: number;
    description: string | null;
    createdAt: string;
    entries: LedgerEntryDto[];
}

export interface PagedTransactionsDto {
    content: TransactionDto[];
    page: number;
    size: number;
    totalElements: number;
    totalPages: number;
    last: boolean;
}

export interface AccountLedgerEntryDto {
    entryId: number;
    transactionId: number;
    referenceId: string;
    transactionType: TransactionType;
    direction: EntryDirection;
    amount: string;
    currency: string;
    description: string | null;
    createdAt: string;
}

export interface PagedLedgerEntriesDto {
    content: AccountLedgerEntryDto[];
    page: number;
    size: number;
    totalElements: number;
    totalPages: number;
    last: boolean;
}

export interface AccountDailyLimitSummaryDto {
    accountId: number;
    accountNumber: string;
    type: AccountType;
    status: AccountStatus;
    balance: string;
    dailyLimit: string;
    dailyLimitUsed: string;
    dailyLimitRemaining: string;
    utilizationPercent: number;
}

export interface CashflowPointDto {
    date: string;
    inflow: string;
    outflow: string;
    net: string;
}

export interface DashboardStatsDto {
    currency: string;
    businessTimezone: string;
    businessDate: string;
    computedAt: string;
    totalAccounts: number;
    activeAccounts: number;
    frozenAccounts: number;
    closedAccounts: number;
    totalBalance: string;
    totalDailyLimit: string;
    totalDailyLimitUsed: string;
    totalDailyLimitRemaining: string;
    dailyLimitUtilizationPercent: number;
    periodInflow: string;
    periodOutflow: string;
    periodNetCashflow: string;
    accounts: AccountDailyLimitSummaryDto[];
    cashflowSeries: CashflowPointDto[];
}

export interface AccountDiscrepancyDto {
    accountId: number;
    accountNumber: string;
    accountType: AccountType;
    storedBalance: string;
    ledgerComputedBalance: string;
    discrepancy: string;
}

export interface ReconciliationReportDto {
    balanced: boolean;
    checkedAt: string;
    currency: string;
    totalAccountsChecked: number;
    totalTransactions: number;
    totalLedgerEntries: number;
    globalLedgerSignedSum: string;
    globalAccountsBalanceSum: string;
    globalLedgerZeroSum: boolean;
    globalAccountsZeroSum: boolean;
    discrepancies: AccountDiscrepancyDto[];
}

export interface ActuatorHealthDto {
    status: string;
    components?: Record<string, { status: string }>;
}

export interface IdempotentApiResult<T> {
    data: T;
    replayed: boolean;
    correlationId: string | null;
}

export interface TransactionSearchParams {
    q?: string;
    type?: TransactionType;
    accountId?: number;
    from?: string;
    to?: string;
    minAmount?: string;
    maxAmount?: string;
    page?: number;
    size?: number;
    sortBy?: "createdAt" | "id" | "referenceId" | "type";
    sortDir?: "asc" | "desc";
}