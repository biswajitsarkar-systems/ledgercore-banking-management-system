import Decimal from "decimal.js";
import { describe, expect, it } from "vitest";
import {
    DECIMAL_19_4_REGEX,
    formatInr,
    nonNegativeMoneySchema,
    positiveMoneySchema,
    StableIdempotencyKeyManager,
    sumMoneyStrings,
    toApiMoneyString,
} from "@/lib/money";

describe("DECIMAL(19,4) money validation and arithmetic", () => {
    it("validates exact DECIMAL(19,4) string patterns", () => {
        expect(DECIMAL_19_4_REGEX.test("0.0001")).toBe(true);
        expect(DECIMAL_19_4_REGEX.test("999999999999999.9999")).toBe(true);
        expect(DECIMAL_19_4_REGEX.test("1250.50")).toBe(true);

        expect(DECIMAL_19_4_REGEX.test("1250.12345")).toBe(false);
        expect(DECIMAL_19_4_REGEX.test("1000000000000000.00")).toBe(false);
        expect(DECIMAL_19_4_REGEX.test("-10.00")).toBe(false);
        expect(DECIMAL_19_4_REGEX.test("1e5")).toBe(false);
    });

    it("enforces positiveMoneySchema and nonNegativeMoneySchema bounds", () => {
        expect(positiveMoneySchema.safeParse("0.0001").success).toBe(true);
        expect(positiveMoneySchema.safeParse("0").success).toBe(false);
        expect(positiveMoneySchema.safeParse("0.0000").success).toBe(false);
        expect(positiveMoneySchema.safeParse("12.12345").success).toBe(false);

        expect(nonNegativeMoneySchema.safeParse("0").success).toBe(true);
        expect(nonNegativeMoneySchema.safeParse("0.0000").success).toBe(true);
        expect(nonNegativeMoneySchema.safeParse("-0.01").success).toBe(false);
    });

    it("avoids IEEE-754 floating-point drift on decimal sums and large amounts", () => {
        const sum = sumMoneyStrings(["0.1", "0.2", "99999999999999.1234"]);
        expect(sum.toFixed(4)).toBe("99999999999999.4234");
        expect(toApiMoneyString("1250.5")).toBe("1250.5000");
        expect(toApiMoneyString(new Decimal("0.1").plus("0.2"))).toBe("0.3000");
    });

    it("formats INR using Indian digit grouping and HALF_EVEN rounding without Number()", () => {
        expect(formatInr("1234567.8900")).toBe("₹12,34,567.89");
        expect(formatInr("-50000.0000")).toBe("-₹50,000.00");
        expect(formatInr("0.0001", 4)).toBe("₹0.0001");
        expect(formatInr("999999999999999.1234", 4)).toBe("₹99,99,99,99,99,99,999.1234");
    });
});

describe("StableIdempotencyKeyManager", () => {
    it("reuses the exact same UUID across retries for an identical payload", () => {
        const manager = new StableIdempotencyKeyManager();
        const payload = { sourceAccountId: 1, destinationAccountId: 2, amount: "500.0000" };

        const firstKey = manager.getKeyForPayload(payload);
        const retryKey = manager.getKeyForPayload({ ...payload });

        expect(firstKey).toBeTruthy();
        expect(retryKey).toBe(firstKey);
        expect(manager.peekKey()).toBe(firstKey);
    });

    it("generates a brand-new key when the payload changes or after explicit reset", () => {
        const manager = new StableIdempotencyKeyManager();
        const keyA = manager.getKeyForPayload({ amount: "100.0000" });
        const keyB = manager.getKeyForPayload({ amount: "200.0000" });

        expect(keyB).not.toBe(keyA);

        manager.reset();
        expect(manager.peekKey()).toBeNull();

        const keyAfterReset = manager.getKeyForPayload({ amount: "200.0000" });
        expect(keyAfterReset).not.toBe(keyB);
    });
});