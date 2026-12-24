import { cva, type VariantProps } from "class-variance-authority";
import type { ComponentProps } from "react";
import { cn } from "@/lib/utils";

const badgeVariants = cva(
    "inline-flex items-center rounded-full border px-2.5 py-0.5 text-[11px] font-semibold transition-colors",
    {
        variants: {
            variant: {
                default: "border-transparent bg-primary/20 text-blue-300",
                secondary: "border-transparent bg-secondary text-secondary-foreground",
                success: "border-emerald-500/30 bg-emerald-500/15 text-emerald-300",
                warning: "border-amber-500/30 bg-amber-500/15 text-amber-300",
                destructive: "border-red-500/30 bg-red-500/15 text-red-300",
                outline: "border-border text-muted-foreground",
            },
        },
        defaultVariants: {
            variant: "default",
        },
    }
);

export type BadgeProps = ComponentProps<"span"> & VariantProps<typeof badgeVariants>;

export function Badge({ className, variant, ...props }: BadgeProps) {
    return <span className={cn(badgeVariants({ variant }), className)} {...props} />;
}