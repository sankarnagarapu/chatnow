# Registration & Login Guide

## Prerequisites

The server must be running:

```bash
./gradlew :server:run
```

This starts a Ktor server on `http://0.0.0.0:8080`. The Gradle task
auto-generates a random JWT secret on first build. A PostgreSQL instance
must be available (see `docker-compose.yml` for a local setup).

---

## Auth Architecture

ChatNow uses **passwordless phone-based authentication** with **TOTP (RFC 6238)**:

- On first registration, the server generates a TOTP secret and returns it
  to the client along with JWT tokens.
- The client stores the TOTP secret securely (Keychain on iOS,
  EncryptedSharedPreferences on Android, sessionStorage on Web).
- On subsequent launches, the client generates a TOTP code locally and
  authenticates silently — no user interaction needed.
- No passwords, no SMS, no Telegram required.

```
App start → stored credentials?
  ├─ Access token valid    → Authenticated
  ├─ Refresh token valid   → POST /auth/refresh → new tokens → Authenticated
  ├─ TOTP secret exists    → generate OTP locally → POST /auth/login → Authenticated
  └─ No credentials        → PhoneInputScreen
```

---

## Flow 1 — New User Registration

```
PhoneInputScreen → POST /auth/register{phoneNumber}
Server: validates E.164 format, checks not duplicate,
        generates TOTP secret, stores user in DB,
        returns AuthResponse{accessToken, refreshToken, totpSecret}
Client: stores tokens + TOTP secret → Authenticated
```

**Step by step:**

1. App starts → no stored credentials → `PhoneInputScreen`.
2. Enter `+919876543210` (E.164 format), tap **Continue**.
3. `POST /auth/register` — server creates the user and returns JWT tokens
   plus the TOTP secret.
4. Client stores everything in platform-specific secure storage.
5. You're now **Authenticated** — the main screen appears.

---

## Flow 2 — Silent Login (Subsequent Launches)

Once registered, every subsequent launch is automatic:

1. **Shortest path**: Access token exists → `Authenticated` immediately.
2. **Refresh path**: Access token expired but refresh token exists →
   `POST /auth/refresh` → new access token.
3. **TOTP path**: No tokens but TOTP secret exists → generate TOTP code
   locally via `TotpGenerator` → `POST /auth/login` → new tokens.
4. **Nothing path**: No credentials at all → `PhoneInputScreen`.

---

## Flow 3 — Recovery (New Device / Reinstall)

If you lose the TOTP secret (new phone, app data cleared):

```
PhoneInputScreen (check "This is a new device")
                         │
                         ▼
              POST /auth/recover{phoneNumber}
                         │
              Server rotates TOTP secret
              (old device's secret is invalidated)
                         │
                         ▼
              Returns new tokens + secret
                         │
                         ▼
                    Authenticated
```

This also invalidates all outstanding refresh tokens, so the old device
cannot refresh its session.

---

## Flow 4 — Token Refresh

Access tokens expire after **15 minutes**. Refresh tokens expire after
**30 days** and are **single-use** (rotation):

```
POST /auth/refresh{refreshToken}
Server:
  1. Validates the refresh token signature and expiry
  2. Extracts the JTI (JWT ID) from the token
  3. Checks if the JTI exists in refresh_tokens table
  4. Deletes the JTI (consumed — one-time use)
  5. If JTI was already consumed → possible replay attack →
     invalidates ALL refresh tokens for this user
  6. Issues new access + refresh token pair
```

This means a stolen refresh token can only be used once before it's
invalidated. If a replay attack is detected, all sessions are terminated.

---

## Rate Limiting

| Endpoint | Limit | Window |
|----------|-------|--------|
| `POST /auth/register` | 3 attempts | 10 minutes |
| `POST /auth/recover` | 3 attempts | 10 minutes |
| `POST /auth/login` | 5 attempts | 5 minutes |

Rate limits are per phone number. Successful login resets the counter.

---

## Server Endpoints

| Endpoint | Purpose |
|----------|---------|
| `POST /auth/register` | New user — returns tokens + TOTP secret |
| `POST /auth/recover` | Existing user, new device — rotates TOTP secret, returns tokens |
| `POST /auth/login` | Silent TOTP login — client sends locally-generated 6-digit code |
| `POST /auth/refresh` | Exchange refresh token for new pair (single-use rotation) |

---

## Security Characteristics

| Aspect | Implementation |
|--------|---------------|
| **Passwordless** | No passwords. Phone number + TOTP secret. |
| **TOTP secrets** | 160-bit random Base32, generated server-side. |
| **Token signing** | HMAC-SHA256 (HS256) with ≥32-char secret. |
| **Access token** | 15 minute validity. |
| **Refresh token** | 30 day validity, single-use with JTI rotation. |
| **Token storage (iOS)** | Keychain via Security.framework, device-passcode protected. |
| **Token storage (Android)** | EncryptedSharedPreferences (AES-256-GCM, keys in Android Keystore). |
| **Token storage (Web)** | sessionStorage (ephemeral — cleared on tab close). |
| **Token storage (Desktop)** | In-memory (lost on restart). |
| **TOTP generation** | Pure Kotlin HMAC-SHA1 (no platform crypto dependencies). |
| **Server verification** | ±30 second tolerance for clock drift. |
| **Device recovery** | Rotates TOTP secret + invalidates all refresh tokens. |
| **Rate limiting** | In-memory sliding window per phone number. |

---

## Common Errors

| Error | Cause | Fix |
|-------|-------|-----|
| `This phone number is already registered` | Phone exists in DB | Use recovery mode |
| `Phone number must be in E.164 format` | Invalid phone format | Use format like +919876543210 |
| `Invalid or expired TOTP code` | Client-server clock skew >30s | Sync device clock |
| `Refresh token has already been used` | JTI replay detected | Re-authenticate |
| `Too many login attempts` | Rate limit hit | Wait 5 minutes |

---

## Quick Cheat Sheet

```
1. START SERVER   → ./gradlew :server:run
2. RUN APP        → (Android/Desktop/iOS/Web)
3. ENTER PHONE    → +919876543210 → tap Continue
4. WELCOME        → You're logged in!
5. NEXT LAUNCH    → Auto-login via silent TOTP
```
