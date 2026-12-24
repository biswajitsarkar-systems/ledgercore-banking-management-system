import Decimal from "decimal.js";
import { z } from "zod";

/**
 * Matches MySQL DECIMAL(19,4): up to 15 integer digits and up to 4 fractional digits.
 */
export const DECIMAL_19_4_REGEX = /^\d{1,15}(\.\d{1,4})?$/;

export const positiveMoneySchema = z
    .string()
    .trim()
    .min(1, "Amount is required")
    .regex(DECIMAL_19_4_REGEX, "Enter a valid amount (max 15 digits, up to 4 decimal places)")
    .refine((val) => {
        try {
            return new Decimal(val).gt(0);
        } catch {
            return false;
        }
    }, "Amount must be greater than 0.0000 INR");

export const nonNegativeMoneySchema = z
    .string()
    .trim()
    .min(1, "Amount is required")
    .regex(DECIMAL_19_4_REGEX, "Enter a valid amount (max 15 digits, up to 4 decimal places)")
    .refine((val) => {
        try {
            return new Decimal(val).gte(0);
        } catch {
            return false;
        }
    }, "Amount must be 0.0000 INR or greater");

export function toDecimal(value: string | Decimal | null | undefined): Decimal {
    if (value instanceof Decimal) {
        return value;
    }
    if (value === null || value === undefined || value.trim() === "") {
        return new Decimal(0);
    }
    return new Decimal(value.trim());
}

export function toApiMoneyString(value: string | Decimal): string {
    return toDecimal(value).toFixed(4, Decimal.ROUND_HALF_EVEN);
}

export function sumMoneyStrings(values: ReadonlyArray<string | null | undefined>): Decimal {
    return values.reduce((acc, current) => acc.plus(toDecimal(current)), new Decimal(0));
}

export function formatIndianGrouping(integerDigits: string): string {
    if (integerDigits.length <= 3) {
        return integerDigits;
    }
    const lastThree = integerDigits.slice(-3);
    const leading = integerDigits.slice(0, -3);
    return `${leading.replace(/\B(?=(\d{2})+(?!\d))/g, ",")},${lastThree}`;
}

/**
 * Pure string/Decimal INR formatter — never converts money through IEEE-754 JS Number.
 */
export function formatInr(
    value: string | Decimal | null | undefined,
    fractionDigits = 2
): string {
    let dec: Decimal;
    try {
        dec = toDecimal(value);
    } catch {
        dec = new Decimal(0);
    }

    const isNegative = dec.isNeg();
    const fixed = dec.abs().toFixed(fractionDigits, Decimal.ROUND_HALF_EVEN);
    const [intPart, fracPart] = fixed.split(".");
    const grouped = formatIndianGrouping(intPart);

    return `${isNegative ? "-" : ""}₹${grouped}${fracPart !== undefined ? `.${fracPart}` : ""}`;
}

export function generateIdempotencyKey(): string {
    if (typeof crypto !== "undefined" && typeof crypto.randomUUID === "function") {
        return crypto.randomUUID();
    }
    return `lc-${Date.now()}-${Math.random().toString(16).slice(2, 14)}`;
}

/**
 * Stable retry-key controller: keeps the exact same UUID v4 across retries/double-clicks
 * and regenerates only when the payload changes or the operation is explicitly reset.
 */
export class StableIdempotencyKeyManager {
    private currentKey: string | null = null;
    private lastFingerprint: string | null = null;

    getKeyForPayload(payload: unknown): string {
        const fingerprint = JSON.stringify(payload);
        if (!this.currentKey || this.lastFingerprint !== fingerprint) {
            this.currentKey = generateIdempotencyKey();
            this.lastFingerprint = fingerprint;
        }
        return this.currentKey;
    }

    peekKey(): string | null {
        return this.currentKey;
    }

    reset(): void {
        this.currentKey = null;
        this.lastFingerprint = null;
    }
}