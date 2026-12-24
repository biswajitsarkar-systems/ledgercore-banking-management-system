import { zodResolver } from "@hookform/resolvers/zod";
import { AlertCircle, CheckCircle2, Loader2, Shield, User } from "lucide-react";
import { useEffect, useState } from "react";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { parseApiError } from "@/api/axiosClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { useAuth } from "@/context/AuthContext";

const profileSchema = z.object({
    fullName: z
        .string()
        .trim()
        .min(1, "Full name is required")
        .max(120, "Full name must be at most 120 characters"),
    email: z
        .string()
        .trim()
        .email("Enter a valid email address")
        .max(255, "Email must be at most 255 characters"),
});

type ProfileFormValues = z.infer<typeof profileSchema>;

export function ProfileView() {
    const { user, updateProfile } = useAuth();
    const [statusMsg, setStatusMsg] = useState<string | null>(null);
    const [errorMsg, setErrorMsg] = useState<string | null>(null);

    const form = useForm<ProfileFormValues>({
        resolver: zodResolver(profileSchema),
        defaultValues: {
            fullName: user?.fullName ?? "",
            email: user?.email ?? "",
        },
    });

    useEffect(() => {
        if (user) {
            form.reset({
                fullName: user.fullName,
                email: user.email,
            });
        }
    }, [user, form]);

    if (!user) {
        return null;
    }

    const onSubmit = async (values: ProfileFormValues) => {
        setStatusMsg(null);
        setErrorMsg(null);
        try {
            await updateProfile(values);
            setStatusMsg("Profile updated successfully.");
        } catch (err) {
            setErrorMsg(parseApiError(err).message);
        }
    };

    return (
        <div className="grid gap-6 md:grid-cols-5">
            <Card className="md:col-span-2">
                <CardHeader>
                    <div className="flex items-center gap-2">
                        <Shield className="h-4 w-4 text-primary" />
                        <CardTitle>Identity Summary</CardTitle>
                    </div>
                    <CardDescription>Immutable credentials &amp; RBAC assignment</CardDescription>
                </CardHeader>
                <CardContent className="space-y-3 text-sm">
                    <div className="flex items-center justify-between py-1.5 border-b border-border/60">
                        <span className="text-muted-foreground">User ID</span>
                        <span className="font-mono">#{user.id}</span>
                    </div>
                    <div className="flex items-center justify-between py-1.5 border-b border-border/60">
                        <span className="text-muted-foreground">Username</span>
                        <span className="font-mono">{user.username}</span>
                    </div>
                    <div className="flex items-center justify-between py-1.5 border-b border-border/60">
                        <span className="text-muted-foreground">Role</span>
                        <Badge variant={user.role === "ADMIN" ? "warning" : "default"}>{user.role}</Badge>
                    </div>
                    <div className="flex items-center justify-between py-1.5 border-b border-border/60">
                        <span className="text-muted-foreground">Created</span>
                        <span className="text-xs font-mono text-slate-300">
                            {new Date(user.createdAt).toLocaleString("en-IN")}
                        </span>
                    </div>
                    <div className="flex items-center justify-between py-1.5">
                        <span className="text-muted-foreground">Last Updated</span>
                        <span className="text-xs font-mono text-slate-300">
                            {new Date(user.updatedAt).toLocaleString("en-IN")}
                        </span>
                    </div>
                </CardContent>
            </Card>

            <Card className="md:col-span-3">
                <CardHeader>
                    <div className="flex items-center gap-2">
                        <User className="h-4 w-4 text-primary" />
                        <CardTitle>Update Profile</CardTitle>
                    </div>
                    <CardDescription>Saves directly via PATCH /api/v1/users/me</CardDescription>
                </CardHeader>
                <CardContent className="space-y-4">
                    {statusMsg && (
                        <div className="flex items-center gap-2 rounded-lg border border-emerald-500/40 bg-emerald-500/10 px-3 py-2 text-xs text-emerald-200">
                            <CheckCircle2 className="h-4 w-4 shrink-0 text-emerald-400" />
                            <span>{statusMsg}</span>
                        </div>
                    )}

                    {errorMsg && (
                        <div
                            role="alert"
                            className="flex items-center gap-2 rounded-lg border border-destructive/40 bg-destructive/10 px-3 py-2 text-xs text-red-200"
                        >
                            <AlertCircle className="h-4 w-4 shrink-0 text-red-400" />
                            <span>{errorMsg}</span>
                        </div>
                    )}

                    <form onSubmit={form.handleSubmit(onSubmit)} className="space-y-4" noValidate>
                        <div className="space-y-1.5">
                            <Label htmlFor="profile-fullname">Full Name</Label>
                            <Input id="profile-fullname" {...form.register("fullName")} />
                            {form.formState.errors.fullName && (
                                <p className="text-xs text-red-400">{form.formState.errors.fullName.message}</p>
                            )}
                        </div>

                        <div className="space-y-1.5">
                            <Label htmlFor="profile-email">Email Address</Label>
                            <Input id="profile-email" type="email" {...form.register("email")} />
                            {form.formState.errors.email && (
                                <p className="text-xs text-red-400">{form.formState.errors.email.message}</p>
                            )}
                        </div>

                        <Button type="submit" disabled={form.formState.isSubmitting || !form.formState.isDirty}>
                            {form.formState.isSubmitting ? (
                                <>
                                    <Loader2 className="h-4 w-4 animate-spin" />
                                    Saving...
                                </>
                            ) : (
                                "Save Changes"
                            )}
                        </Button>
                    </form>
                </CardContent>
            </Card>
        </div>
    );
}