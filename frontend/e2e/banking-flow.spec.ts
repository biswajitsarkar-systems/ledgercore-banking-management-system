import { expect, test } from "@playwright/test";

test("Login -> Decimal Validation -> Atomic Transfer -> Duplicate-Hit Idempotency -> Double-Entry Ledger Drawer", async ({
    page,
}) => {
    let checkingBalance = "10000.0000";
    let savingsBalance = "2000.0000";
    let usedToday = "0.0000";
    const seenKeys = new Map<string, Record<string, unknown>>();
    const postedTransactions: Array<Record<string, unknown>> = [];

    await page.route("**/actuator/health", async (route) => {
        await route.fulfill({
            status: 200,
            contentType: "application/json",
            body: JSON.stringify({ status: "UP" }),
        });
    });

    await page.route("**/api/v1/auth/refresh", async (route) => {
        await route.fulfill({ status: 401, contentType: "application/json", body: "{}" });
    });

    await page.route("**/api/v1/auth/login", async (route) => {
        await route.fulfill({
            status: 200,
            contentType: "application/json",
            body: JSON.stringify({
                accessToken: "e2e-memory-jwt-token",
                tokenType: "Bearer",
                expiresIn: 900,
                user: {
                    id: 10,
                    username: "biswajit",
                    email: "biswajit@ledgercore.local",
                    fullName: "Biswajit Sarkar",
                    role: "CUSTOMER",
                    createdAt: "2026-12-20T10:00:00Z",
                    updatedAt: "2026-12-24T10:00:00Z",
                },
            }),
        });
    });

    await page.route("**/api/v1/accounts", async (route) => {
        await route.fulfill({
            status: 200,
            contentType: "application/json",
            body: JSON.stringify([
                {
                    id: 101,
                    accountNumber: "LC-CHK-100000000101",
                    ownerUserId: 10,
                    type: "CHECKING",
                    currency: "INR",
                    status: "ACTIVE",
                    balance: checkingBalance,
                    dailyLimit: "50000.0000",
                    createdAt: "2026-12-20T10:00:00Z",
                    updatedAt: "2026-12-24T10:00:00Z",
                },
                {
                    id: 102,
                    accountNumber: "LC-SAV-100000000102",
                    ownerUserId: 10,
                    type: "SAVINGS",
                    currency: "INR",
                    status: "ACTIVE",
                    balance: savingsBalance,
                    dailyLimit: "50000.0000",
                    createdAt: "2026-12-20T10:05:00Z",
                    updatedAt: "2026-12-24T10:05:00Z",
                },
            ]),
        });
    });

    await page.route("**/api/v1/dashboard/stats*", async (route) => {
        const remaining = (50000 - Number(usedToday)).toFixed(4);
        await route.fulfill({
            status: 200,
            contentType: "application/json",
            body: JSON.stringify({
                currency: "INR",
                businessTimezone: "Asia/Kolkata",
                businessDate: "2026-12-25",
                computedAt: "2026-12-25T06:00:00Z",
                totalAccounts: 2,
                activeAccounts: 2,
                frozenAccounts: 0,
                closedAccounts: 0,
                totalBalance: "12000.0000",
                totalDailyLimit: "100000.0000",
                totalDailyLimitUsed: usedToday,
                totalDailyLimitRemaining: (100000 - Number(usedToday)).toFixed(4),
                dailyLimitUtilizationPercent: Number(((Number(usedToday) / 100000) * 100).toFixed(2)),
                periodInflow: "0.0000",
                periodOutflow: usedToday,
                periodNetCashflow: `-${usedToday}`,
                accounts: [
                    {
                        accountId: 101,
                        accountNumber: "LC-CHK-100000000101",
                        type: "CHECKING",
                        status: "ACTIVE",
                        balance: checkingBalance,
                        dailyLimit: "50000.0000",
                        dailyLimitUsed: usedToday,
                        dailyLimitRemaining: remaining,
                        utilizationPercent: Number(((Number(usedToday) / 50000) * 100).toFixed(2)),
                    },
                ],
                cashflowSeries: [],
            }),
        });
    });

    await page.route("**/api/v1/transactions*", async (route) => {
        await route.fulfill({
            status: 200,
            contentType: "application/json",
            body: JSON.stringify({
                content: postedTransactions,
                page: 0,
                size: 10,
                totalElements: postedTransactions.length,
                totalPages: postedTransactions.length > 0 ? 1 : 0,
                last: true,
            }),
        });
    });

    await page.route("**/api/v1/transfers", async (route) => {
        const headers = route.request().headers();
        const key = headers["idempotency-key"];
        expect(key).toBeTruthy();

        const body = route.request().postDataJSON() as {
            sourceAccountId: number;
            destinationAccountId: number;
            amount: string;
            description?: string;
        };

        if (seenKeys.has(key)) {
            await route.fulfill({
                status: 201,
                contentType: "application/json",
                headers: { "Idempotency-Replayed": "true" },
                body: JSON.stringify(seenKeys.get(key)),
            });
            return;
        }

        expect(body.amount).toBe("1250.5000");
        checkingBalance = "8749.5000";
        savingsBalance = "3250.5000";
        usedToday = "1250.5000";

        const tx = {
            id: 901,
            referenceId: "TXN-TRF-E2E901",
            type: "TRANSFER",
            reversesTransactionId: null,
            initiatedByUserId: 10,
            description: body.description ?? null,
            createdAt: "2026-12-25T06:05:00Z",
            entries: [
                {
                    id: 9001,
                    accountId: 101,
                    accountNumber: "LC-CHK-100000000101",
                    direction: "DEBIT",
                    amount: "1250.5000",
                    currency: "INR",
                    createdAt: "2026-12-25T06:05:00Z",
                },
                {
                    id: 9002,
                    accountId: 102,
                    accountNumber: "LC-SAV-100000000102",
                    direction: "CREDIT",
                    amount: "1250.5000",
                    currency: "INR",
                    createdAt: "2026-12-25T06:05:00Z",
                },
            ],
        };

        seenKeys.set(key, tx);
        postedTransactions.unshift(tx);

        await route.fulfill({
            status: 201,
            contentType: "application/json",
            headers: { "Idempotency-Replayed": "false" },
            body: JSON.stringify(tx),
        });
    });

    // 1. Login
    await page.goto("/");
    await page.getByLabel("Email").fill("biswajit@ledgercore.local");
    await page.getByLabel("Password").fill("StrongPass123!");
    await page.locator('button[type="submit"]').click();

    await expect(page.getByText("Biswajit Sarkar")).toBeVisible();
    await expect(page.getByText("API UP")).toBeVisible();

    // 2. Zod decimal guardrail blocks 5 decimal places client-side
    await page.getByLabel("Destination Account ID").fill("102");
    await page.getByTestId("amount-input").fill("10.12345");
    await page.getByTestId("submit-movement-btn").click();
    await expect(page.getByText(/up to 4 decimal places/i)).toBeVisible();

    // 3. Execute valid atomic transfer
    await page.getByTestId("amount-input").fill("1250.50");
    await page.getByLabel("Description (optional)").fill("E2E Rent Transfer");
    await page.getByTestId("submit-movement-btn").click();

    await expect(page.getByText(/Committed TRANSFER TXN-TRF-E2E901/)).toBeVisible();
    await expect(page.getByText("₹8,749.50").first()).toBeVisible();

    // 4. Duplicate-Hit Demo reuses the exact same Idempotency-Key with zero double-debit
    await page.getByTestId("duplicate-hit-btn").click();
    await expect(page.getByText(/Duplicate-Hit Verified \(Idempotency-Replayed: true\)/)).toBeVisible();
    expect(seenKeys.size).toBe(1);

    // 5. Open Double-Entry Ledger Drawer from Transaction History table
    await page.getByTestId("inspect-tx-901").click();
    const drawer = page.getByTestId("ledger-drawer");
    await expect(drawer).toBeVisible();
    await expect(drawer.getByText("Double-Entry Invariant Verified (DEBIT = CREDIT)")).toBeVisible();
    await expect(drawer.getByTestId("ledger-entry-row")).toHaveCount(2);
    await expect(drawer.getByText("DEBIT", { exact: true })).toBeVisible();
    await expect(drawer.getByText("CREDIT", { exact: true })).toBeVisible();
    await expect(drawer.getByText("-₹1,250.5000")).toBeVisible();
    await expect(drawer.getByText("+₹1,250.5000")).toBeVisible();
});