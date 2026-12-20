const inrFormatter = new Intl.NumberFormat("en-IN", {
    minimumFractionDigits: 2,
    maximumFractionDigits: 4,
});

export function formatInr(amount: number | string | null | undefined): string {
    const numeric = typeof amount === "string" ? Number(amount) : (amount ?? 0);
    if (!Number.isFinite(numeric)) {
        return "₹0.00";
    }
    return `₹${inrFormatter.format(numeric)}`;
}

export function formatDateTime(iso: string | null | undefined): string {
    if (!iso) {
        return "—";
    }
    const date = new Date(iso);
    if (Number.isNaN(date.getTime())) {
        return iso;
    }
    return date.toLocaleString("en-IN", {
        day: "2-digit",
        month: "short",
        year: "numeric",
        hour: "2-digit",
        minute: "2-digit",
        second: "2-digit",
    });
}