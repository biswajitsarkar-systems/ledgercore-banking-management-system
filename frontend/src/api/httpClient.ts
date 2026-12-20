import type {
    Account,
    AccountStatus,
    AuthResponse,
    CreateAccountRequest,
    DepositRequest,
    IdempotentResponse,
    LoginRequest,
    PagedLedgerEntries,
    ProblemDetail,
    ReconciliationReport,
    RegisterRequest,
    ReversalRequest,
    TransactionResponse,
    TransferRequest,
    WithdrawalRequest,
} from "../types/api";

export class ApiError extends Error {
    readonly status: number;
    readonly title: string;
    readonly fieldErrors: Record<string, string>;

    constructor(problem: ProblemDetail) {
        super(problem.detail || problem.title || `Request failed (${problem.status})`);
        this.name = "ApiError";
        this.status = problem.status;
        this.title = problem.title || "Error";
        this.fieldErrors = problem.errors || {};
    }
}

let inMemoryAccessToken: string | null = null;
let pendingRefresh: Promise<AuthResponse | null> | null = null;

export function setAccessToken(token: string | null): void {
    inMemoryAccessToken = token;
}

export function getAccessToken(): string | null {
    return inMemoryAccessToken;
}

export function generateIdempotencyKey(prefix = "web"): string {
    if (typeof crypto !== "undefined" && typeof crypto.randomUUID === "function") {
        return `${prefix}-${crypto.randomUUID()}`;
    }
    return `${prefix}-${Date.now()}-${Math.random().toString(36).slice(2, 12)}`;
}

async function parseError(response: Response): Promise<ApiError> {
    try {
        const body = (await response.json()) as Partial<ProblemDetail>;
        return new ApiError({
            status: body.status ?? response.status,
            title: body.title ?? response.statusText,
            detail: body.detail ?? `Request failed with HTTP ${response.status}`,
            errors: body.errors,
        });
    } catch {
        return new ApiError({
            status: response.status,
            title: response.statusText || "Request Failed",
            detail: `Request failed with HTTP ${response.status}`,
        });
    }
}

export async function refreshSession(): Promise<AuthResponse | null> {
    if (pendingRefresh) {
        return pendingRefresh;
    }

    pendingRefresh = (async () => {
        try {
            const response = await fetch("/api/v1/auth/refresh", {
                method: "POST",
                credentials: "include",
            });
            if (!response.ok) {
                inMemoryAccessToken = null;
                return null;
            }
            const data = (await response.json()) as AuthResponse;
            inMemoryAccessToken = data.accessToken;
            return data;
        } catch {
            inMemoryAccessToken = null;
            return null;
        } finally {
            pendingRefresh = null;
        }
    })();

    return pendingRefresh;
}

interface RequestOptions {
    method?: string;
    body?: unknown;
    idempotencyKey?: string;
    skipAuthRefresh?: boolean;
}

async function rawRequest<T>(path: string, options: RequestOptions = {}): Promise<{ data: T; response: Response }> {
    const headers: Record<string, string> = {};
    if (options.body !== undefined) {
        headers["Content-Type"] = "application/json";
    }
    if (inMemoryAccessToken) {
        headers["Authorization"] = `Bearer ${inMemoryAccessToken}`;
    }
    if (options.idempotencyKey) {
        headers["Idempotency-Key"] = options.idempotencyKey;
    }

    const response = await fetch(path, {
        method: options.method ?? "GET",
        headers,
        body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
        credentials: "include",
    });

    if (response.status === 401 && !options.skipAuthRefresh && !path.startsWith("/api/v1/auth/")) {
        const refreshed = await refreshSession();
        if (refreshed) {
            return rawRequest<T>(path, { ...options, skipAuthRefresh: true });
        }
    }

    if (!response.ok) {
        throw await parseError(response);
    }

    if (response.status === 204) {
        return { data: undefined as T, response };
    }

    const text = await response.text();
    const data = (text ? JSON.parse(text) : undefined) as T;
    return { data, response };
}

export const api = {
    auth: {
        async register(payload: RegisterRequest): Promise<AuthResponse> {
            const { data } = await rawRequest<AuthResponse>("/api/v1/auth/register", {
                method: "POST",
                body: payload,
                skipAuthRefresh: true,
            });
            setAccessToken(data.accessToken);
            return data;
        },

        async login(payload: LoginRequest): Promise<AuthResponse> {
            const { data } = await rawRequest<AuthResponse>("/api/v1/auth/login", {
                method: "POST",
                body: payload,
                skipAuthRefresh: true,
            });
            setAccessToken(data.accessToken);
            return data;
        },

        async logout(): Promise<void> {
            try {
                await rawRequest<void>("/api/v1/auth/logout", {
                    method: "POST",
                    skipAuthRefresh: true,
                });
            } finally {
                setAccessToken(null);
            }
        },

        refresh: refreshSession,
    },

    accounts: {
        async listMine(): Promise<Account[]> {
            const { data } = await rawRequest<Account[]>("/api/v1/accounts");
            return data;
        },

        async create(payload: CreateAccountRequest): Promise<Account> {
            const { data } = await rawRequest<Account>("/api/v1/accounts", {
                method: "POST",
                body: payload,
            });
            return data;
        },

        async close(accountId: number): Promise<Account> {
            const { data } = await rawRequest<Account>(`/api/v1/accounts/${accountId}/close`, {
                method: "POST",
            });
            return data;
        },

        async ledgerEntries(accountId: number, page = 0, size = 10): Promise<PagedLedgerEntries> {
            const { data } = await rawRequest<PagedLedgerEntries>(
                `/api/v1/accounts/${accountId}/ledger-entries?page=${page}&size=${size}`
            );
            return data;
        },
    },

    ledger: {
        async deposit(
            payload: DepositRequest,
            idempotencyKey = generateIdempotencyKey("dep")
        ): Promise<IdempotentResponse<TransactionResponse>> {
            const { data, response } = await rawRequest<TransactionResponse>("/api/v1/deposits", {
                method: "POST",
                body: payload,
                idempotencyKey,
            });
            return { data, replayed: response.headers.get("Idempotency-Replayed") === "true" };
        },

        async withdraw(
            payload: WithdrawalRequest,
            idempotencyKey = generateIdempotencyKey("wdr")
        ): Promise<IdempotentResponse<TransactionResponse>> {
            const { data, response } = await rawRequest<TransactionResponse>("/api/v1/withdrawals", {
                method: "POST",
                body: payload,
                idempotencyKey,
            });
            return { data, replayed: response.headers.get("Idempotency-Replayed") === "true" };
        },

        async transfer(
            payload: TransferRequest,
            idempotencyKey = generateIdempotencyKey("trf")
        ): Promise<IdempotentResponse<TransactionResponse>> {
            const { data, response } = await rawRequest<TransactionResponse>("/api/v1/transfers", {
                method: "POST",
                body: payload,
                idempotencyKey,
            });
            return { data, replayed: response.headers.get("Idempotency-Replayed") === "true" };
        },
    },

    admin: {
        async listAccounts(status?: AccountStatus): Promise<Account[]> {
            const query = status ? `?status=${encodeURIComponent(status)}` : "";
            const { data } = await rawRequest<Account[]>(`/api/v1/admin/accounts${query}`);
            return data;
        },

        async freezeAccount(accountId: number): Promise<Account> {
            const { data } = await rawRequest<Account>(`/api/v1/admin/accounts/${accountId}/freeze`, {
                method: "POST",
            });
            return data;
        },

        async unfreezeAccount(accountId: number): Promise<Account> {
            const { data } = await rawRequest<Account>(`/api/v1/admin/accounts/${accountId}/unfreeze`, {
                method: "POST",
            });
            return data;
        },

        async updateDailyLimit(accountId: number, dailyLimit: number): Promise<Account> {
            const { data } = await rawRequest<Account>(`/api/v1/admin/accounts/${accountId}/daily-limit`, {
                method: "PATCH",
                body: { dailyLimit },
            });
            return data;
        },

        async reverseTransaction(
            transactionId: number,
            payload: ReversalRequest,
            idempotencyKey = generateIdempotencyKey("rev")
        ): Promise<IdempotentResponse<TransactionResponse>> {
            const { data, response } = await rawRequest<TransactionResponse>(
                `/api/v1/admin/transactions/${transactionId}/reverse`,
                {
                    method: "POST",
                    body: payload,
                    idempotencyKey,
                }
            );
            return { data, replayed: response.headers.get("Idempotency-Replayed") === "true" };
        },

        async reconcileLedger(): Promise<ReconciliationReport> {
            const { data } = await rawRequest<ReconciliationReport>("/api/v1/admin/ledger/reconciliation");
            return data;
        },
    },
};