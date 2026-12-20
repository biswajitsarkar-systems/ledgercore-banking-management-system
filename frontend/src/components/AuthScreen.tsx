import { useState } from "react";
import type { FormEvent } from "react";
import { ApiError } from "../api/httpClient";
import { useAuth } from "../context/AuthContext";

type AuthMode = "login" | "register";

export function AuthScreen() {
    const { login, register } = useAuth();
    const [mode, setMode] = useState<AuthMode>("login");

    const [email, setEmail] = useState("");
    const [password, setPassword] = useState("");
    const [username, setUsername] = useState("");
    const [fullName, setFullName] = useState("");

    const [submitting, setSubmitting] = useState(false);
    const [errorMessage, setErrorMessage] = useState<string | null>(null);
    const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

    function switchMode(nextMode: AuthMode) {
        setMode(nextMode);
        setErrorMessage(null);
        setFieldErrors({});
    }

    async function handleSubmit(event: FormEvent<HTMLFormElement>) {
        event.preventDefault();
        setErrorMessage(null);
        setFieldErrors({});
        setSubmitting(true);

        try {
            if (mode === "login") {
                await login({ email: email.trim(), password });
            } else {
                await register({
                    username: username.trim(),
                    email: email.trim(),
                    password,
                    fullName: fullName.trim(),
                });
            }
        } catch (err) {
            if (err instanceof ApiError) {
                setErrorMessage(err.message);
                setFieldErrors(err.fieldErrors);
            } else {
                setErrorMessage("Unable to reach LedgerCore API. Ensure backend is running.");
            }
        } finally {
            setSubmitting(false);
        }
    }

    return (
        <div className="auth-layout">
            <div className="auth-card">
                <div className="brand-header">
                    <div className="brand-mark">LC</div>
                    <div>
                        <h1>LedgerCore</h1>
                        <p className="muted">Double-Entry Banking Management System</p>
                    </div>
                </div>

                <div className="tab-strip" role="tablist" aria-label="Authentication mode">
                    <button
                        type="button"
                        role="tab"
                        aria-selected={mode === "login"}
                        className={mode === "login" ? "tab-btn active" : "tab-btn"}
                        onClick={() => switchMode("login")}
                    >
                        Sign In
                    </button>
                    <button
                        type="button"
                        role="tab"
                        aria-selected={mode === "register"}
                        className={mode === "register" ? "tab-btn active" : "tab-btn"}
                        onClick={() => switchMode("register")}
                    >
                        Create Account
                    </button>
                </div>

                {errorMessage && (
                    <div className="alert alert-error" role="alert">
                        {errorMessage}
                    </div>
                )}

                <form className="form-stack" onSubmit={handleSubmit}>
                    {mode === "register" && (
                        <>
                            <label className="field">
                                <span>Full Name</span>
                                <input
                                    type="text"
                                    required
                                    maxLength={120}
                                    value={fullName}
                                    onChange={(e) => setFullName(e.target.value)}
                                    placeholder="Biswajit Sarkar"
                                />
                                {fieldErrors.fullName && <small className="field-error">{fieldErrors.fullName}</small>}
                            </label>

                            <label className="field">
                                <span>Username</span>
                                <input
                                    type="text"
                                    required
                                    minLength={3}
                                    maxLength={50}
                                    value={username}
                                    onChange={(e) => setUsername(e.target.value)}
                                    placeholder="biswajit.sarkar"
                                />
                                {fieldErrors.username && <small className="field-error">{fieldErrors.username}</small>}
                            </label>
                        </>
                    )}

                    <label className="field">
                        <span>Email Address</span>
                        <input
                            type="email"
                            required
                            autoComplete="email"
                            value={email}
                            onChange={(e) => setEmail(e.target.value)}
                            placeholder="name@example.com"
                        />
                        {fieldErrors.email && <small className="field-error">{fieldErrors.email}</small>}
                    </label>

                    <label className="field">
                        <span>Password</span>
                        <input
                            type="password"
                            required
                            minLength={mode === "register" ? 8 : 1}
                            autoComplete={mode === "login" ? "current-password" : "new-password"}
                            value={password}
                            onChange={(e) => setPassword(e.target.value)}
                            placeholder={mode === "register" ? "Minimum 8 characters" : "Enter your password"}
                        />
                        {fieldErrors.password && <small className="field-error">{fieldErrors.password}</small>}
                    </label>

                    <button type="submit" className="btn btn-primary" disabled={submitting}>
                        {submitting
                            ? "Please wait..."
                            : mode === "login"
                                ? "Sign In to LedgerCore"
                                : "Register Customer Account"}
                    </button>
                </form>

                <p className="auth-footnote muted">
                    Protected by in-memory JWT access tokens and HttpOnly SameSite=Strict cookie rotation.
                </p>
            </div>
        </div>
    );
}