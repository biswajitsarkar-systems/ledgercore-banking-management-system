import { zodResolver } from "@hookform/resolvers/zod";
import { AlertCircle, Clock, Landmark, Loader2, ShieldCheck } from "lucide-react";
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

const loginSchema = z.object({
    email: z.string().trim().email("Enter a valid email address"),
    password: z.string().min(1, "Password is required"),
});

const registerSchema = z.object({
    username: z
        .string()
        .trim()
        .min(3, "Username must be at least 3 characters")
        .max(50, "Username must be at most 50 characters")
        .regex(/^[a-zA-Z0-9._-]+$/, "Only letters, digits, dots, underscores, and hyphens allowed"),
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
    password: z
        .string()
        .min(8, "Password must be at least 8 characters")
        .max(100, "Password must be at most 100 characters"),
});

type LoginFormValues = z.infer<typeof loginSchema>;
type RegisterFormValues = z.infer<typeof registerSchema>;

export function AuthScreen() {
    const { login, register: registerUser } = useAuth();
    const [mode, setMode] = useState<"login" | "register">("login");
    const [apiError, setApiError] = useState<string | null>(null);
    const [retryCountdown, setRetryCountdown] = useState<number>(0);

    const loginForm = useForm<LoginFormValues>({
        resolver: zodResolver(loginSchema),
        defaultValues: { email: "", password: "" },
    });

    const registerForm = useForm<RegisterFormValues>({
        resolver: zodResolver(registerSchema),
        defaultValues: { username: "", fullName: "", email: "", password: "" },
    });

    useEffect(() => {
        if (retryCountdown <= 0) {
            return;
        }
        const timer = window.setInterval(() => {
            setRetryCountdown((prev) => (prev <= 1 ? 0 : prev - 1));
        }, 1000);
        return () => window.clearInterval(timer);
    }, [retryCountdown]);

    const handleModeSwitch = (nextMode: "login" | "register") => {
        setMode(nextMode);
        setApiError(null);
    };

    const onLoginSubmit = async (values: LoginFormValues) => {
        setApiError(null);
        try {
            await login(values);
        } catch (err) {
            const parsed = parseApiError(err);
            setApiError(parsed.message);
            if (parsed.status === 429 && parsed.retryAfterSeconds) {
                setRetryCountdown(parsed.retryAfterSeconds);
            }
        }
    };

    const onRegisterSubmit = async (values: RegisterFormValues) => {
        setApiError(null);
        try {
            await registerUser(values);
        } catch (err) {
            const parsed = parseApiError(err);
            setApiError(parsed.message);
        }
    };

    return (
        <div className="min-h-screen flex items-center justify-center bg-background px-4 py-10">
            <div className="w-full max-w-md space-y-6">
                <div className="flex flex-col items-center text-center space-y-2">
                    <div className="h-12 w-12 rounded-xl bg-primary/15 border border-primary/30 flex items-center justify-center text-primary">
                        <Landmark className="h-6 w-6" />
                    </div>
                    <h1 className="text-2xl font-bold tracking-tight">LedgerCore</h1>
                    <p className="text-sm text-muted-foreground">
                        Double-Entry Core Banking &amp; Real-Time Ledger Engine
                    </p>
                    <div className="flex items-center gap-2 pt-1">
                        <Badge variant="default">DECIMAL(19,4) INR</Badge>
                        <Badge variant="success">HttpOnly Cookie Auth</Badge>
                    </div>
                </div>

                <Card className="border-border/80">
                    <CardHeader className="pb-4">
                        <div className="grid grid-cols-2 gap-2 rounded-lg bg-secondary/70 p-1 mb-3">
                            <button
                                type="button"
                                onClick={() => handleModeSwitch("login")}
                                className={`rounded-md py-1.5 text-sm font-medium transition cursor-pointer ${mode === "login"
                                    ? "bg-primary text-primary-foreground shadow-xs"
                                    : "text-muted-foreground hover:text-foreground"
                                    }`}
                            >
                                Sign In
                            </button>
                            <button
                                type="button"
                                onClick={() => handleModeSwitch("register")}
                                className={`rounded-md py-1.5 text-sm font-medium transition cursor-pointer ${mode === "register"
                                    ? "bg-primary text-primary-foreground shadow-xs"
                                    : "text-muted-foreground hover:text-foreground"
                                    }`}
                            >
                                Create Account
                            </button>
                        </div>
                        <CardTitle>{mode === "login" ? "Welcome back" : "Open your LedgerCore profile"}</CardTitle>
                        <CardDescription>
                            {mode === "login"
                                ? "Sign in with your registered email and password."
                                : "Self-registration creates a standard CUSTOMER banking profile."}
                        </CardDescription>
                    </CardHeader>

                    <CardContent className="space-y-4">
                        {retryCountdown > 0 && (
                            <div
                                role="alert"
                                className="flex items-center gap-2.5 rounded-lg border border-amber-500/40 bg-amber-500/10 px-3 py-2.5 text-xs text-amber-200"
                            >
                                <Clock className="h-4 w-4 shrink-0 text-amber-400" />
                                <span>
                                    Rate limit reached (HTTP 429). Retry unlocked in{" "}
                                    <strong className="font-mono">{retryCountdown}s</strong>.
                                </span>
                            </div>
                        )}

                        {apiError && (
                            <div
                                role="alert"
                                className="flex items-start gap-2.5 rounded-lg border border-destructive/40 bg-destructive/10 px-3 py-2.5 text-xs text-red-200"
                            >
                                <AlertCircle className="h-4 w-4 shrink-0 text-red-400 mt-0.5" />
                                <span>{apiError}</span>
                            </div>
                        )}

                        {mode === "login" ? (
                            <form onSubmit={loginForm.handleSubmit(onLoginSubmit)} className="space-y-4" noValidate>
                                <div className="space-y-1.5">
                                    <Label htmlFor="login-email">Email</Label>
                                    <Input
                                        id="login-email"
                                        type="email"
                                        autoComplete="email"
                                        placeholder="you@example.com"
                                        {...loginForm.register("email")}
                                    />
                                    {loginForm.formState.errors.email && (
                                        <p className="text-xs text-red-400">{loginForm.formState.errors.email.message}</p>
                                    )}
                                </div>

                                <div className="space-y-1.5">
                                    <Label htmlFor="login-password">Password</Label>
                                    <Input
                                        id="login-password"
                                        type="password"
                                        autoComplete="current-password"
                                        placeholder="••••••••"
                                        {...loginForm.register("password")}
                                    />
                                    {loginForm.formState.errors.password && (
                                        <p className="text-xs text-red-400">{loginForm.formState.errors.password.message}</p>
                                    )}
                                </div>

                                <Button
                                    type="submit"
                                    className="w-full"
                                    disabled={loginForm.formState.isSubmitting || retryCountdown > 0}
                                >
                                    {loginForm.formState.isSubmitting ? (
                                        <>
                                            <Loader2 className="h-4 w-4 animate-spin" />
                                            Signing in...
                                        </>
                                    ) : retryCountdown > 0 ? (
                                        `Locked (${retryCountdown}s)`
                                    ) : (
                                        "Sign In"
                                    )}
                                </Button>
                            </form>
                        ) : (
                            <form onSubmit={registerForm.handleSubmit(onRegisterSubmit)} className="space-y-3.5" noValidate>
                                <div className="space-y-1.5">
                                    <Label htmlFor="reg-username">Username</Label>
                                    <Input
                                        id="reg-username"
                                        autoComplete="username"
                                        placeholder="biswajit.sarkar"
                                        {...registerForm.register("username")}
                                    />
                                    {registerForm.formState.errors.username && (
                                        <p className="text-xs text-red-400">{registerForm.formState.errors.username.message}</p>
                                    )}
                                </div>

                                <div className="space-y-1.5">
                                    <Label htmlFor="reg-fullname">Full Name</Label>
                                    <Input
                                        id="reg-fullname"
                                        autoComplete="name"
                                        placeholder="Biswajit Sarkar"
                                        {...registerForm.register("fullName")}
                                    />
                                    {registerForm.formState.errors.fullName && (
                                        <p className="text-xs text-red-400">{registerForm.formState.errors.fullName.message}</p>
                                    )}
                                </div>

                                <div className="space-y-1.5">
                                    <Label htmlFor="reg-email">Email</Label>
                                    <Input
                                        id="reg-email"
                                        type="email"
                                        autoComplete="email"
                                        placeholder="you@example.com"
                                        {...registerForm.register("email")}
                                    />
                                    {registerForm.formState.errors.email && (
                                        <p className="text-xs text-red-400">{registerForm.formState.errors.email.message}</p>
                                    )}
                                </div>

                                <div className="space-y-1.5">
                                    <Label htmlFor="reg-password">Password</Label>
                                    <Input
                                        id="reg-password"
                                        type="password"
                                        autoComplete="new-password"
                                        placeholder="Minimum 8 characters"
                                        {...registerForm.register("password")}
                                    />
                                    {registerForm.formState.errors.password && (
                                        <p className="text-xs text-red-400">{registerForm.formState.errors.password.message}</p>
                                    )}
                                </div>

                                <Button type="submit" className="w-full" disabled={registerForm.formState.isSubmitting}>
                                    {registerForm.formState.isSubmitting ? (
                                        <>
                                            <Loader2 className="h-4 w-4 animate-spin" />
                                            Creating account...
                                        </>
                                    ) : (
                                        "Create Customer Account"
                                    )}
                                </Button>
                            </form>
                        )}

                        <div className="flex items-center gap-2 pt-2 border-t border-border/70 text-[11px] text-muted-foreground">
                            <ShieldCheck className="h-3.5 w-3.5 text-emerald-400 shrink-0" />
                            <span>Access JWT lives strictly in memory; rotating refresh token is HttpOnly.</span>
                        </div>
                    </CardContent>
                </Card>
            </div>
        </div>
    );
}