import { QueryClient, QueryClientProvider, useQuery, useQueryClient } from "@tanstack/react-query";
import { Activity, Landmark, Loader2, LogOut, ShieldAlert, UserCircle2, Wallet } from "lucide-react";
import { useState } from "react";
import { ledgerApi } from "@/api/axiosClient";
import { AdminWorkspace } from "@/components/AdminWorkspace";
import { AuthScreen } from "@/components/AuthScreen";
import { CustomerWorkspace } from "@/components/CustomerWorkspace";
import { ProfileView } from "@/components/ProfileView";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { AuthProvider, useAuth } from "@/context/AuthContext";

type WorkspaceView = "banking" | "admin" | "profile";

const queryClient = new QueryClient({
    defaultOptions: {
        queries: {
            retry: 1,
            refetchOnWindowFocus: false,
            staleTime: 15_000,
        },
    },
});

function ActuatorHealthBadge() {
    const { data, isError, isLoading } = useQuery({
        queryKey: ["actuator-health"],
        queryFn: ledgerApi.getHealth,
        refetchInterval: 30_000,
        retry: false,
    });

    if (isLoading) {
        return (
            <Badge variant="outline" className="gap-1.5">
                <Activity className="h-3 w-3 animate-pulse" />
                Checking API
            </Badge>
        );
    }

    const isUp = !isError && data?.status === "UP";
    return (
        <Badge variant={isUp ? "success" : "destructive"} className="gap-1.5">
            <span
                className={`h-2 w-2 rounded-full ${isUp ? "bg-emerald-400" : "bg-red-400"}`}
                aria-hidden="true"
            />
            API {isUp ? "UP" : data?.status ?? "DOWN"}
        </Badge>
    );
}

function BankingShell() {
    const { user, initializing, logout } = useAuth();
    const qc = useQueryClient();
    const [activeView, setActiveView] = useState<WorkspaceView>("banking");

    if (initializing) {
        return (
            <div className="min-h-screen flex items-center justify-center bg-background text-muted-foreground gap-2.5">
                <Loader2 className="h-5 w-5 animate-spin text-primary" />
                <span className="text-sm">Restoring secure LedgerCore session...</span>
            </div>
        );
    }

    if (!user) {
        return <AuthScreen />;
    }

    const isAdmin = user.role === "ADMIN";
    const currentView: WorkspaceView =
        !isAdmin && activeView === "admin" ? "banking" : activeView;

    const handleLogout = async () => {
        await logout();
        qc.clear();
    };

    return (
        <div className="min-h-screen bg-background text-foreground">
            <div className="mx-auto max-w-7xl px-4 py-5 space-y-5">
                <header className="flex flex-wrap items-center justify-between gap-4 rounded-xl border border-border bg-card px-5 py-4 shadow-sm">
                    <div className="flex items-center gap-3">
                        <div className="h-10 w-10 rounded-lg bg-primary/15 border border-primary/30 flex items-center justify-center text-primary">
                            <Landmark className="h-5 w-5" />
                        </div>
                        <div>
                            <div className="flex items-center gap-2">
                                <h1 className="text-lg font-bold tracking-tight">LedgerCore</h1>
                                <ActuatorHealthBadge />
                            </div>
                            <p className="text-xs text-muted-foreground">
                                Core Banking &amp; Double-Entry Ledger Engine
                            </p>
                        </div>
                    </div>

                    <div className="flex items-center gap-4">
                        <div className="text-right">
                            <div className="flex items-center justify-end gap-2">
                                <span className="text-sm font-semibold">{user.fullName}</span>
                                <Badge variant={isAdmin ? "warning" : "default"}>{user.role}</Badge>
                            </div>
                            <div className="text-xs text-muted-foreground">{user.email}</div>
                        </div>
                        <Button variant="outline" size="sm" onClick={() => void handleLogout()}>
                            <LogOut className="h-3.5 w-3.5" />
                            Sign Out
                        </Button>
                    </div>
                </header>

                <nav className="flex flex-wrap items-center gap-2" aria-label="Workspace navigation">
                    <Button
                        variant={currentView === "banking" ? "default" : "secondary"}
                        size="sm"
                        onClick={() => setActiveView("banking")}
                    >
                        <Wallet className="h-4 w-4" />
                        Banking Workspace
                    </Button>

                    {isAdmin && (
                        <Button
                            variant={currentView === "admin" ? "default" : "secondary"}
                            size="sm"
                            onClick={() => setActiveView("admin")}
                        >
                            <ShieldAlert className="h-4 w-4" />
                            Admin Control Center
                        </Button>
                    )}

                    <Button
                        variant={currentView === "profile" ? "default" : "secondary"}
                        size="sm"
                        onClick={() => setActiveView("profile")}
                    >
                        <UserCircle2 className="h-4 w-4" />
                        My Profile
                    </Button>
                </nav>

                <main>
                    {currentView === "banking" && <CustomerWorkspace />}
                    {currentView === "admin" && isAdmin && <AdminWorkspace />}
                    {currentView === "profile" && <ProfileView />}
                </main>
            </div>
        </div>
    );
}

export function App() {
    return (
        <QueryClientProvider client={queryClient}>
            <AuthProvider>
                <BankingShell />
            </AuthProvider>
        </QueryClientProvider>
    );
}

export default App;