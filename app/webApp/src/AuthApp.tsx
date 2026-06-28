import {useEffect, useState, useCallback} from 'react';
import type {AuthState} from './auth/auth.ts';
import {startAuth, doRegister, doRecover, logout} from './auth/auth.ts';

export function AuthApp() {
    const [authState, setAuthState] = useState<AuthState>({type: "loading"});
    const [phone, setPhone] = useState("");
    const [isRecovery, setIsRecovery] = useState(false);

    useEffect(() => {
        startAuth().then(setAuthState);
    }, []);

    const handleSubmit = useCallback(async () => {
        if (!phone.trim()) return;
        setAuthState(isRecovery ? await doRecover(phone.trim()) : await doRegister(phone.trim()));
    }, [phone, isRecovery]);

    const handleLogout = useCallback(() => {
        setAuthState(logout());
    }, []);

    if (authState.type === "loading") {
        return <div className="auth-view"><div className="spinner"/></div>;
    }

    if (authState.type === "authenticated") {
        return <ChatApp onLogout={handleLogout} />;
    }

    return (
        <div className="auth-view">
            <div className="auth-icon">💬</div>
            <h1>ChatNow</h1>
            <p className="auth-subtitle">Enter your phone number to continue</p>

            {authState.type === "error" && (
                <p className="auth-error">{authState.message}</p>
            )}

            <input
                className="auth-input"
                type="tel"
                placeholder="+919876543210"
                value={phone}
                onChange={e => setPhone(e.target.value)}
                onKeyDown={e => e.key === "Enter" && handleSubmit()}
            />

            <label className="auth-checkbox">
                <input type="checkbox" checked={isRecovery} onChange={e => setIsRecovery(e.target.checked)}/>
                <span>This is a new device (recovery mode)</span>
            </label>

            <button
                className="auth-button"
                disabled={!phone.trim()}
                onClick={handleSubmit}
            >
                {isRecovery ? "Recover Account" : "Continue"}
            </button>

            <p className="auth-footer">
                Your account is secured with two-factor authentication
            </p>
        </div>
    );
}
