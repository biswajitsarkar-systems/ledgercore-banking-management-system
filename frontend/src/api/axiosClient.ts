import axios, { AxiosError, type AxiosInstance, type InternalAxiosRequestConfig } from "axios";
import type {
    AccountDto,
    AccountStatus,
    ActuatorHealthDto,
    AuthTokenResponse,
    DashboardStatsDto,
    IdempotentApiResult,
    PagedLedgerEntriesDto,
    PagedTransactionsDto,
    ProblemDetail,
    ReconciliationReportDto,
    TransactionDto,
    TransactionSearchParams,
    UserProfile,
} from "@/types/ledger";

const REFRESH_LOCK_NAME = "ledgercore-refresh";
const AUTH_BYPASS_PATHS = [
    "/api/v1/auth/login",
    "/api/v1/auth/register",
    "/api/v1/auth/refresh",
    "/api/v1/auth/logout",
];

interface RetryableConfig extends InternalAxiosRequestConfig {
    _retry?: boolean;
}

export class ApiClientError extends Error {
    readonly status: number;
    readonly problem: ProblemDetail | null;
    readonly retryAfterSeconds: number | null;
    readonly correlationId: string | null;

    constructor(
        message: string,
        status: number,
        problem: ProblemDetail | null,
        retryAfterSeconds: number | null,
        correlationId: string | null
    ) {
        super(message);
        this.name = "ApiClientError";
        this.status = status;
        this.problem = problem;
        this.retryAfterSeconds = retryAfterSeconds;
        this.correlationId = correlationId;
    }
}

let inMemoryAccessToken: string | null = null;
let inFlightRefresh: Promise<AuthTokenResponse | null> | null = null;
let unauthorizedHandler: (() => void) | null = null;

export function getAccessToken(): string | null {
    return inMemoryAccessToken;
}

export function setAccessToken(token: string | null): void {
    inMemoryAccessToken = token;
}

export function setUnauthorizedHandler(handler: (() => void) | null): void {
    unauthorizedHandler = handler;
}

export function readResponseHeader(headers: unknown, name: string): string | null {
    if (!headers || typeof headers !== "object") {
        return null;
    }
    const maybeGetter = headers as { get?: (key: string) => unknown };
    if (typeof maybeGetter.get === "function") {
        const val = maybeGetter.get(name);
        return val !== undefined && val !== null ? String(val) : null;
    }
    const record = headers as Record<string, unknown>;
    const direct = record[name] ?? record[name.toLowerCase()];
    return direct !== undefined && direct !== null ? String(direct) : null;
}

export function parseApiError(error: unknown): ApiClientError {
    if (error instanceof ApiClientError) {
        return error;
    }

    if (axios.isAxiosError(error)) {
        const axiosErr = error as AxiosError<ProblemDetail>;
        const status = axiosErr.response?.status ?? 0;
        const data = axiosErr.response?.data;
        const problem: ProblemDetail | null = data && typeof data === "object" ? data : null;

        const retryHeader = readResponseHeader(axiosErr.response?.headers, "retry-after");
        const parsedRetry =
            retryHeader && !Number.isNaN(Number(retryHeader))
                ? Math.max(1, Math.ceil(Number(retryHeader)))
                : typeof problem?.retryAfterSeconds === "number"
                    ? problem.retryAfterSeconds
                    : null;

        const correlationId =
            readResponseHeader(axiosErr.response?.headers, "x-correlation-id") ??
            problem?.correlationId ??
            null;

        const firstFieldError = problem?.errors ? Object.values(problem.errors)[0] : undefined;
        const message =
            firstFieldError ||
            problem?.detail ||
            problem?.title ||
            axiosErr.message ||
            "Request failed. Please try again.";

        return new ApiClientError(message, status, problem, parsedRetry, correlationId);
    }

    if (error instanceof Error) {
        return new ApiClientError(error.message, 0, null, null, null);
    }

    return new ApiClientError("Unexpected error occurred.", 0, null, null, null);
}

async function withRefreshLock<T>(task: () => Promise<T>): Promise<T> {
    if (typeof navigator !== "undefined" && navigator.locks && typeof navigator.locks.request === "function") {
        return navigator.locks.request(REFRESH_LOCK_NAME, async () => task());
    }
    return task();
}

const rawClient: AxiosInstance = axios.create({
    withCredentials: true,
    headers: {
        "Content-Type": "application/json",
    },
});

export async function refreshSessionWithWebLock(): Promise<AuthTokenResponse | null> {
    if (inFlightRefresh) {
        return inFlightRefresh;
    }

    inFlightRefresh = withRefreshLock(async () => {
        try {
            const response = await rawClient.post<AuthTokenResponse>("/api/v1/auth/refresh");
            setAccessToken(response.data.accessToken);
            return response.data;
        } catch {
            setAccessToken(null);
            return null;
        }
    }).finally(() => {
        inFlightRefresh = null;
    });

    return inFlightRefresh;
}

export const apiClient: AxiosInstance = axios.create({
    withCredentials: true,
    headers: {
        "Content-Type": "application/json",
    },
});

apiClient.interceptors.request.use((config) => {
    if (inMemoryAccessToken) {
        config.headers.set("Authorization", `Bearer ${inMemoryAccessToken}`);
    }
    return config;
});

apiClient.interceptors.response.use(
    (response) => response,
    async (error: AxiosError<ProblemDetail>) => {
        const originalConfig = error.config as RetryableConfig | undefined;
        const status = error.response?.status;
        const requestUrl = originalConfig?.url ?? "";
        const isAuthBypass = AUTH_BYPASS_PATHS.some((path) => requestUrl.includes(path));

        if (status === 401 && originalConfig && !originalConfig._retry && !isAuthBypass) {
            originalConfig._retry = true;
            const refreshed = await refreshSessionWithWebLock();
            if (refreshed?.accessToken) {
                originalConfig.headers.set("Authorization", `Bearer ${refreshed.accessToken}`);
                return apiClient(originalConfig);
            }
            if (unauthorizedHandler) {
                unauthorizedHandler();
            }
        }

        return Promise.reject(parseApiError(error));
    }
);

export const ledgerApi = {
    async login(payload: { email: string; password: string }): Promise<AuthTokenResponse> {
        const { data } = await apiClient.post<AuthTokenResponse>("/api/v1/auth/login", payload);
        setAccessToken(data.accessToken);
        return data;
    },

    async register(payload: {
        username: string;
        email: string;
        password: string;
        fullName: string;
    }): Promise<AuthTokenResponse> {
        const { data } = await apiClient.post<AuthTokenResponse>("/api/v1/auth/register", payload);
        setAccessToken(data.accessToken);
        return data;
    },

    async logout(): Promise<void> {
        try {
            await apiClient.post("/api/v1/auth/logout");
        } finally {
            setAccessToken(null);
        }
    },

    async getMe(): Promise<UserProfile> {
        const { data } = await apiClient.get<UserProfile>("/api/v1/users/me");
        return data;
    },

    async updateMe(payload: { fullName?: string; email?: string }): Promise<UserProfile> {
        const { data } = await apiClient.patch<UserProfile>("/api/v1/users/me", payload);
        return data;
    },

    async getMyAccounts(): Promise<AccountDto[]> {
        const { data } = await apiClient.get<AccountDto[]>("/api/v1/accounts");
        return data;
    },

    async createAccount(type: "CHECKING" | "SAVINGS"): Promise<AccountDto> {
        const { data } = await apiClient.post<AccountDto>("/api/v1/accounts", { type });
        return data;
    },

    async updateAccountStatus(accountId: number, status: AccountStatus): Promise<AccountDto> {
        const { data } = await apiClient.patch<AccountDto>(`/api/v1/accounts/${accountId}/status`, {
            status,
        });
        return data;
    },

    async deposit(
        payload: { accountId: number; amount: string; description?: string },
        idempotencyKey: string
    ): Promise<IdempotentApiResult<TransactionDto>> {
        const response = await apiClient.post<TransactionDto>("/api/v1/deposits", payload, {
            headers: { "Idempotency-Key": idempotencyKey },
        });
        return {
            data: response.data,
            replayed: readResponseHeader(response.headers, "idempotency-replayed") === "true",
            correlationId: readResponseHeader(response.headers, "x-correlation-id"),
        };
    },

    async withdraw(
        payload: { accountId: number; amount: string; description?: string },
        idempotencyKey: string
    ): Promise<IdempotentApiResult<TransactionDto>> {
        const response = await apiClient.post<TransactionDto>("/api/v1/withdrawals", payload, {
            headers: { "Idempotency-Key": idempotencyKey },
        });
        return {
            data: response.data,
            replayed: readResponseHeader(response.headers, "idempotency-replayed") === "true",
            correlationId: readResponseHeader(response.headers, "x-correlation-id"),
        };
    },

    async transfer(
        payload: {
            sourceAccountId: number;
            destinationAccountId: number;
            amount: string;
            description?: string;
        },
        idempotencyKey: string
    ): Promise<IdempotentApiResult<TransactionDto>> {
        const response = await apiClient.post<TransactionDto>("/api/v1/transfers", payload, {
            headers: { "Idempotency-Key": idempotencyKey },
        });
        return {
            data: response.data,
            replayed: readResponseHeader(response.headers, "idempotency-replayed") === "true",
            correlationId: readResponseHeader(response.headers, "x-correlation-id"),
        };
    },

    async searchTransactions(params: TransactionSearchParams = {}): Promise<PagedTransactionsDto> {
        const { data } = await apiClient.get<PagedTransactionsDto>("/api/v1/transactions", { params });
        return data;
    },

    async getTransaction(transactionId: number): Promise<TransactionDto> {
        const { data } = await apiClient.get<TransactionDto>(`/api/v1/transactions/${transactionId}`);
        return data;
    },

    async getAccountLedgerEntries(
        accountId: number,
        page = 0,
        size = 15
    ): Promise<PagedLedgerEntriesDto> {
        const { data } = await apiClient.get<PagedLedgerEntriesDto>(
            `/api/v1/accounts/${accountId}/ledger-entries`,
            { params: { page, size } }
        );
        return data;
    },

    async getDashboardStats(params?: {
        accountId?: number;
        days?: number;
        allAccounts?: boolean;
    }): Promise<DashboardStatsDto> {
        const { data } = await apiClient.get<DashboardStatsDto>("/api/v1/dashboard/stats", {
            params,
        });
        return data;
    },

    async listAdminAccounts(status?: AccountStatus): Promise<AccountDto[]> {
        const { data } = await apiClient.get<AccountDto[]>("/api/v1/admin/accounts", {
            params: status ? { status } : undefined,
        });
        return data;
    },

    async updateAdminDailyLimit(accountId: number, dailyLimit: string): Promise<AccountDto> {
        const { data } = await apiClient.patch<AccountDto>(
            `/api/v1/admin/accounts/${accountId}/daily-limit`,
            { dailyLimit }
        );
        return data;
    },

    async reverseTransaction(
        transactionId: number,
        reason: string,
        idempotencyKey: string
    ): Promise<IdempotentApiResult<TransactionDto>> {
        const response = await apiClient.post<TransactionDto>(
            `/api/v1/admin/transactions/${transactionId}/reverse`,
            { reason },
            { headers: { "Idempotency-Key": idempotencyKey } }
        );
        return {
            data: response.data,
            replayed: readResponseHeader(response.headers, "idempotency-replayed") === "true",
            correlationId: readResponseHeader(response.headers, "x-correlation-id"),
        };
    },

    async getReconciliationReport(): Promise<ReconciliationReportDto> {
        const { data } = await apiClient.get<ReconciliationReportDto>("/api/v1/admin/reconciliation");
        return data;
    },

    async getHealth(): Promise<ActuatorHealthDto> {
        const { data } = await rawClient.get<ActuatorHealthDto>("/actuator/health");
        return data;
    },
};