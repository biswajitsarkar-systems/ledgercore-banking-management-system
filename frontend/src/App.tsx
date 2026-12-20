import { AuthScreen } from "./components/AuthScreen";
import { AuthProvider, useAuth } from "./context/AuthContext";

function BankingShell() {
    const { user, initializing, logout } = useAuth();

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
                            <span className={user.role === "ADMIN" ? "badge badge-admin" : "badge badge-customer"}>
                                {user.role}
                            </span>
                        </div>
                        <div className="muted">{user.email}</div>
                    </div>
                    <button type="button" className="btn btn-ghost" onClick={() => void logout()}>
                        Sign Out
                    </button>
                </div>
            </header>

            <main className="panel">
                <h3>Session Authenticated</h3>
                <p className="muted" style={{ marginTop: 8 }}>
                    Signed in as <strong className="mono">{user.username}</strong> (ID #{user.id}). Access token is
                    stored in memory only, and refresh cookie rotation is active. Customer accounts, transfers,
                    withdrawals, and admin controls will mount in this workspace next.
                </p>
            </main>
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