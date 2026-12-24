import { AxiosError, AxiosHeaders } from "axios";
import { describe, expect, it } from "vitest";
import {
    getAccessToken,
    parseApiError,
    readResponseHeader,
    setAccessToken,
} from "@/api/axiosClient";

describe("axiosClient token & RFC 7807 error parsing", () => {
    it("stores and clears access token strictly in memory", () => {
        setAccessToken("jwt-memory-token");
        expect(getAccessToken()).toBe("jwt-memory-token");

        setAccessToken(null);
        expect(getAccessToken()).toBeNull();
    });

    it("extracts 429 Retry-After header, correlationId, and ProblemDetail message", () => {
        const headers = new AxiosHeaders({
            "retry-after": "37",
            "x-correlation-id": "corr-998877",
        });

        const err = new AxiosError(
            "Request failed with status code 429",
            "ERR_BAD_REQUEST",
            undefined,
            undefined,
            {
                status: 429,
                statusText: "Too Many Requests",
                headers,
                config: { headers: new AxiosHeaders() },
                data: {
                    title: "Too Many Requests",
                    status: 429,
                    detail: "Transfer rate limit exceeded.",
                    retryAfterSeconds: 37,
                },
            }
        );

        const parsed = parseApiError(err);
        expect(parsed.status).toBe(429);
        expect(parsed.retryAfterSeconds).toBe(37);
        expect(parsed.correlationId).toBe("corr-998877");
        expect(parsed.message).toBe("Transfer rate limit exceeded.");
    });

    it("prefers field-level validation error messages from ProblemDetail.errors", () => {
        const headers = new AxiosHeaders({ "x-correlation-id": "corr-val-1" });
        const err = new AxiosError(
            "Bad Request",
            "ERR_BAD_REQUEST",
            undefined,
            undefined,
            {
                status: 400,
                statusText: "Bad Request",
                headers,
                config: { headers: new AxiosHeaders() },
                data: {
                    title: "Validation Failed",
                    status: 400,
                    detail: "One or more request fields are invalid.",
                    errors: {
                        amount: "Amount must be greater than 0.0000 INR",
                    },
                },
            }
        );

        const parsed = parseApiError(err);
        expect(parsed.status).toBe(400);
        expect(parsed.message).toBe("Amount must be greater than 0.0000 INR");
    });

    it("reads headers case-insensitively from plain objects and AxiosHeaders", () => {
        expect(readResponseHeader({ "Idempotency-Replayed": "true" }, "Idempotency-Replayed")).toBe(
            "true"
        );
        expect(readResponseHeader({ "idempotency-replayed": "true" }, "Idempotency-Replayed")).toBe(
            "true"
        );
        expect(readResponseHeader(new AxiosHeaders({ "Retry-After": "15" }), "retry-after")).toBe(
            "15"
        );
    });
});