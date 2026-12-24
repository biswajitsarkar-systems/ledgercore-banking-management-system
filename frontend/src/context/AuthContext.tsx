import {
    createContext,
    useCallback,
    useContext,
    useEffect,
    useState,
    type ReactNode,
} from "react";
import {
    ledgerApi,
    refreshSessionWithWebLock,
    setUnauthorizedHandler,
} from "@/api/axiosClient";
import type { UserProfile } from "@/types/ledger";

export interface LoginPayload {
    email: string;
    password: string;
}

export interface RegisterPayload {
    username: string;
    email: string;
    password: string;
    fullName: string;
}

export interface UpdateProfilePayload {
    fullName?: string;
    email?: string;
}

interface AuthContextValue {
    user: UserProfile | null;
    initializing: boolean;
    login: (payload: LoginPayload) => Promise<void>;
    register: (payload: RegisterPayload) => Promise<void>;
    logout: () => Promise<void>;
    updateProfile: (payload: UpdateProfilePayload) => Promise<UserProfile>;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
    const [user, setUser] = useState<UserProfile | null>(null);
    const [initializing, setInitializing] = useState(true);

    useEffect(() => {
        let active = true;
        setUnauthorizedHandler(() => {
            if (active) {
                setUser(null);
            }
        });

        void (async () => {
            const refreshed = await refreshSessionWithWebLock();
            if (active) {
                setUser(refreshed?.user ?? null);
                setInitializing(false);
            }
        })();

        return () => {
            active = false;
            setUnauthorizedHandler(null);
        };
    }, []);

    const login = useCallback(async (payload: LoginPayload) => {
        const response = await ledgerApi.login(payload);
        setUser(response.user);
    }, []);

    const register = useCallback(async (payload: RegisterPayload) => {
        const response = await ledgerApi.register(payload);
        setUser(response.user);
    }, []);

    const logout = useCallback(async () => {
        await ledgerApi.logout();
        setUser(null);
    }, []);

    const updateProfile = useCallback(async (payload: UpdateProfilePayload) => {
        const updated = await ledgerApi.updateMe(payload);
        setUser(updated);
        return updated;
    }, []);

    return (
        <AuthContext.Provider value={{ user, initializing, login, register, logout, updateProfile }}>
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