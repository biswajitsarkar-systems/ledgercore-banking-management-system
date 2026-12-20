export type UserRole = "CUSTOMER" | "ADMIN";
export type AccountType = "CHECKING" | "SAVINGS" | "SYSTEM_CASH";
export type AccountStatus = "ACTIVE" | "FROZEN" | "CLOSED";
export type TransactionType = "TRANSFER" | "DEPOSIT" | "WITHDRAWAL" | "REVERSAL";
export type EntryDirection = "DEBIT" | "CREDIT";

export interface ProblemDetail {
    type?: string;
    title?: string;
    status: number;
    detail?: string;
    instance?: string;
    timestamp?: string;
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

export interface AuthResponse {
    accessToken: string;
    tokenType: string;
    expiresIn: number;
    user: UserProfile;
}

export interface RegisterRequest {
    username: string;
    email: string;
    password: string;
    fullName: string;
}

export interface LoginRequest {
    email: string;
    password: string;
}

export interface Account {
    id: number;
    accountNumber: string;
    ownerUserId: number;
    type: AccountType;
    currency: string;
    status: AccountStatus;
    balance: number;
    dailyLimit: number;
    createdAt: string;
    updatedAt: string;
}

export interface CreateAccountRequest {
    type: "CHECKING" | "SAVINGS";
    dailyLimit?: number;
}

export interface DepositRequest {
    accountId: number;
    amount: number;
    description?: string;
}

export interface WithdrawalRequest {
    accountId: number;
    amount: number;
    description?: string;
}

export interface TransferRequest {
    sourceAccountId: number;
    destinationAccountId: number;
    amount: number;
    description?: string;
}

export interface ReversalRequest {
    reason: string;
}

export interface LedgerEntry {
    id: number;
    accountId: number;
    accountNumber: string;
    direction: EntryDirection;
    amount: number;
    currency: string;
    createdAt: string;
}

export interface TransactionResponse {
    id: number;
    referenceId: string;
    type: TransactionType;
    reversesTransactionId: number | null;
    initiatedByUserId: number;
    description: string | null;
    createdAt: string;
    entries: LedgerEntry[];
}

export interface AccountLedgerEntry {
    entryId: number;
    transactionId: number;
    referenceId: string;
    transactionType: TransactionType;
    direction: EntryDirection;
    amount: number;
    currency: string;
    description: string | null;
    createdAt: string;
}

export interface PagedLedgerEntries {
    content: AccountLedgerEntry[];
    page: number;
    size: number;
    totalElements: number;
    totalPages: number;
    last: boolean;
}

export interface AccountDiscrepancy {
    accountId: number;
    accountNumber: string;
    accountType: AccountType;
    storedBalance: number;
    ledgerComputedBalance: number;
    discrepancy: number;
}

export interface ReconciliationReport {
    balanced: boolean;
    checkedAt: string;
    currency: string;
    totalAccountsChecked: number;
    totalTransactions: number;
    totalLedgerEntries: number;
    globalLedgerSignedSum: number;
    globalAccountsBalanceSum: number;
    globalLedgerZeroSum: boolean;
    globalAccountsZeroSum: boolean;
    discrepancies: AccountDiscrepancy[];
}

export interface IdempotentResponse<T> {
    data: T;
    replayed: boolean;
}