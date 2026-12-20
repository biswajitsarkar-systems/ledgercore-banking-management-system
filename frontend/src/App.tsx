import { useState } from "react";
import { AuthScreen } from "./components/AuthScreen";
import { CustomerWorkspace } from "./components/CustomerWorkspace";
import { AuthProvider, useAuth } from "./context/AuthContext";

type WorkspaceView = "banking" | "admin";

function BankingShell() {
    const { user, initializing, logout } = useAuth();
    const [activeView, setActiveView] = useState<WorkspaceView>("banking");

    if (initializing) {
        return (
            <div className="centered-screen">
                <p>Restoring secure LedgerCore session...</p>
            </div>
        );
    }

    if (!user) {
        return <AuthScreen />;
    }

    const isAdmin = user.role === "ADMIN";
    const currentView: WorkspaceView = isAdmin ? activeView : "banking";

    return (
        <div className="app-shell">
            <header className="topbar">
                <div className="topbar-brand">
                    <div className="brand-mark">LC</div>
                    <div>
                        <h2>LedgerCore</h2>
                        <p className="muted">Core Banking &amp; Double-Entry Ledger</p>
                    </div>
                </div>

                <div className="topbar-user">
                    <div className="user-meta">
                        <div>
                            <strong>{user.fullName}</strong>{" "}
                            <span className={isAdmin ? "badge badge-admin" : "badge badge-customer"}>
                                {user.role}
                            </span>
                        </div>
                        <div className="muted">{user.email}</div>
                    </div>
                    <button type="button" className="btn btn-ghost btn-sm" onClick={() => void logout()}>
                        Sign Out
                    </button>
                </div>
            </header>

            {isAdmin && (
                <nav className="nav-bar" aria-label="Workspace switcher">
                    <button
                        type="button"
                        className={currentView === "banking" ? "nav-pill active" : "nav-pill"}
                        onClick={() => setActiveView("banking")}
                    >
                        Banking Workspace
                    </button>
                    <button
                        type="button"
                        className={currentView === "admin" ? "nav-pill active" : "nav-pill"}
                        onClick={() => setActiveView("admin")}
                    >
                        Admin Control Center
                    </button>
                </nav>
            )}

            {currentView === "banking" ? (
                <CustomerWorkspace />
            ) : (
                <section className="panel">
                    <h3>Admin Control Center</h3>
                    <p className="muted" style={{ marginTop: 8 }}>
                        Cash deposits, freeze/unfreeze, daily limit updates, transaction reversals, and live ledger
                        reconciliation will mount here in M07.3.
                    </p>
                </section>
            )}
        </div>
    );
}

export function App() {
    return (
        <AuthProvider>
            <BankingShell />
        </AuthProvider>
    );
}

export default App;