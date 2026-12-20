import { createContext, useCallback, useContext, useEffect, useState } from "react";
import type { ReactNode } from "react";
import { api } from "../api/httpClient";
import type { LoginRequest, RegisterRequest, UserProfile } from "../types/api";

interface AuthContextValue {
    user: UserProfile | null;
    initializing: boolean;
    login: (payload: LoginRequest) => Promise<void>;
    register: (payload: RegisterRequest) => Promise<void>;
    logout: () => Promise<void>;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
    const [user, setUser] = useState<UserProfile | null>(null);
    const [initializing, setInitializing] = useState(true);

    useEffect(() => {
        let active = true;
        void (async () => {
            const refreshed = await api.auth.refresh();
            if (active) {
                setUser(refreshed?.user ?? null);
                setInitializing(false);
            }
        })();

        return () => {
            active = false;
        };
    }, []);

    const login = useCallback(async (payload: LoginRequest) => {
        const response = await api.auth.login(payload);
        setUser(response.user);
    }, []);

    const register = useCallback(async (payload: RegisterRequest) => {
        const response = await api.auth.register(payload);
        setUser(response.user);
    }, []);

    const logout = useCallback(async () => {
        await api.auth.logout();
        setUser(null);
    }, []);

    return (
        <AuthContext.Provider value={{ user, initializing, login, register, logout }}>
            {children}
        </AuthContext.Provider>
    );
}

export function useAuth(): AuthContextValue {
    const context = useContext(AuthContext);
    if (!context) {
        throw new Error("useAuth must be used inside AuthProvider");
    }
    return context;
}