// ─── Storage keys ───────────────────────────────────────────────────────────

const KEY_ACCESS_TOKEN = "auth_access_token"
const KEY_REFRESH_TOKEN = "auth_refresh_token"
const KEY_TOTP_SECRET = "auth_totp_secret"
const KEY_PHONE = "auth_phone"

function save(key: string, value: string) { sessionStorage.setItem(key, value) }
function get(key: string): string | null { return sessionStorage.getItem(key) }
function remove(key: string) { sessionStorage.removeItem(key) }

// ─── Types ──────────────────────────────────────────────────────────────────

export interface AuthResponse {
    accessToken: string
    refreshToken: string
    expiresIn: number
    totpSecret: string | null
}

export interface ErrorResponse {
    error: string
    message: string
}

export type AuthState =
    | { type: "loading" }
    | { type: "unauthenticated" }
    | { type: "authenticated"; phone: string }
    | { type: "error"; message: string }

// ─── Server URL ─────────────────────────────────────────────────────────────

const SERVER_URL = "http://localhost:8080"

// ─── HTTP helpers ───────────────────────────────────────────────────────────

async function postJson<T>(path: string, body: unknown): Promise<T> {
    const res = await fetch(`${SERVER_URL}${path}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body),
    })
    const data = await res.json()
    if (!res.ok) throw new Error((data as ErrorResponse).message ?? "Request failed")
    return data as T
}

// ─── TOTP (RFC 6238) ────────────────────────────────────────────────────────

/** Decode a Base32 string (RFC 4648, no padding required). */
function decodeBase32(input: string): Uint8Array {
    const alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    const cleaned = input.toUpperCase().replace(/=+$/, "")
    const bytes: number[] = []
    let buffer = 0
    let bitsLeft = 0
    for (const char of cleaned) {
        const value = alphabet.indexOf(char)
        if (value < 0) continue
        buffer = (buffer << 5) | value
        bitsLeft += 5
        if (bitsLeft >= 8) {
            bitsLeft -= 8
            bytes.push((buffer >> bitsLeft) & 0xFF)
        }
    }
    return new Uint8Array(bytes)
}

/** HMAC-SHA1 (RFC 2104). */
function hmacSha1(key: Uint8Array, data: Uint8Array): Uint8Array {
    const blockSize = 64
    const keyBytes = key.length > blockSize ? sha1(key) : key
    const paddedKey = new Uint8Array(blockSize)
    paddedKey.set(keyBytes)

    const ipad = paddedKey.map(b => b ^ 0x36)
    const opad = paddedKey.map(b => b ^ 0x5C)
    const inner = sha1(new Uint8Array([...ipad, ...data]))
    return sha1(new Uint8Array([...opad, ...inner]))
}

/** SHA-1 (RFC 3174). */
function sha1(input: Uint8Array): Uint8Array {
    const rotateLeft = (x: number, n: number) => ((x << n) | (x >>> (32 - n))) >>> 0

    let h0 = 0x67452301
    let h1 = 0xEFCDAB89
    let h2 = 0x98BADCFE
    let h3 = 0x10325476
    let h4 = 0xC3D2E1F0

    const bitLen = input.length * 8
    const padded = new Uint8Array((Math.floor((input.length + 8) / 64) + 1) * 64)
    padded.set(input)
    padded[input.length] = 0x80
    const dv = new DataView(padded.buffer)
    dv.setBigUint64(padded.length - 8, BigInt(bitLen), false)

    for (let chunk = 0; chunk < padded.length; chunk += 64) {
        const w = new Uint32Array(80)
        for (let i = 0; i < 16; i++) {
            const off = chunk + i * 4
            w[i] = dv.getUint32(off, false)
        }
        for (let i = 16; i < 80; i++) {
            const v = w[i - 3] ^ w[i - 8] ^ w[i - 14] ^ w[i - 16]
            w[i] = rotateLeft(v, 1)
        }

        let a = h0, b = h1, c = h2, d = h3, e = h4
        for (let i = 0; i < 80; i++) {
            let f: number, k: number
            if (i < 20) { f = (b & c) | (~b & d); k = 0x5A827999 }
            else if (i < 40) { f = b ^ c ^ d; k = 0x6ED9EBA1 }
            else if (i < 60) { f = (b & c) | (b & d) | (c & d); k = 0x8F1BBCDC }
            else { f = b ^ c ^ d; k = 0xCA62C1D6 }
            const temp = (rotateLeft(a, 5) + f + e + k + w[i]) >>> 0
            e = d; d = c; c = rotateLeft(b, 30); b = a; a = temp
        }
        h0 = (h0 + a) >>> 0
        h1 = (h1 + b) >>> 0
        h2 = (h2 + c) >>> 0
        h3 = (h3 + d) >>> 0
        h4 = (h4 + e) >>> 0
    }

    const out = new Uint8Array(20)
    const view = new DataView(out.buffer)
    view.setUint32(0, h0, false)
    view.setUint32(4, h1, false)
    view.setUint32(8, h2, false)
    view.setUint32(12, h3, false)
    view.setUint32(16, h4, false)
    return out
}

/** Generate a 6-digit TOTP code for the given base32 secret. */
function generateTotp(secret: string): string {
    const counter = BigInt(Math.floor(Date.now() / 1000 / 30))
    const msg = new Uint8Array(8)
    for (let i = 0; i < 8; i++) {
        msg[i] = Number((counter >> BigInt(56 - 8 * i)) & BigInt(0xFF))
    }
    const key = decodeBase32(secret.replace(/\s/g, ""))
    const hmac = hmacSha1(key, msg)
    const offset = hmac[hmac.length - 1] & 0x0F
    const code = ((hmac[offset] & 0x7F) << 24) |
                 ((hmac[offset + 1] & 0xFF) << 16) |
                 ((hmac[offset + 2] & 0xFF) << 8) |
                 (hmac[offset + 3] & 0xFF)
    return String(code % 1_000_000).padStart(6, "0")
}

// ─── Auth API ───────────────────────────────────────────────────────────────

export async function register(phoneNumber: string): Promise<AuthResponse> {
    return postJson("/auth/register", { phoneNumber })
}

export async function recover(phoneNumber: string): Promise<AuthResponse> {
    return postJson("/auth/recover", { phoneNumber })
}

export async function login(phoneNumber: string, otp: string): Promise<AuthResponse> {
    return postJson("/auth/login", { phoneNumber, otp })
}

export async function refresh(refreshToken: string): Promise<AuthResponse> {
    return postJson("/auth/refresh", { refreshToken })
}

// ─── Auth state machine (in-memory) ─────────────────────────────────────────

export async function startAuth(): Promise<AuthState> {
    const phone = get(KEY_PHONE)
    if (!phone) return { type: "unauthenticated" }

    // Check cached access token
    const accessToken = get(KEY_ACCESS_TOKEN)
    if (accessToken) return { type: "authenticated", phone }

    // Try refresh token
    const refreshToken = get(KEY_REFRESH_TOKEN)
    if (refreshToken) {
        try {
            const res = await refresh(refreshToken)
            save(KEY_ACCESS_TOKEN, res.accessToken)
            save(KEY_REFRESH_TOKEN, res.refreshToken)
            return { type: "authenticated", phone }
        } catch {
            remove(KEY_ACCESS_TOKEN)
            remove(KEY_REFRESH_TOKEN)
        }
    }

    // Try silent TOTP login
    const secret = get(KEY_TOTP_SECRET)
    if (secret) {
        try {
            const otp = generateTotp(secret)
            const res = await login(phone, otp)
            save(KEY_ACCESS_TOKEN, res.accessToken)
            save(KEY_REFRESH_TOKEN, res.refreshToken)
            return { type: "authenticated", phone }
        } catch {
            clearAuth()
            return { type: "unauthenticated" }
        }
    }

    return { type: "unauthenticated" }
}

export async function doRegister(phone: string): Promise<AuthState> {
    try {
        const res = await register(phone)
        save(KEY_PHONE, phone)
        save(KEY_ACCESS_TOKEN, res.accessToken)
        save(KEY_REFRESH_TOKEN, res.refreshToken)
        if (res.totpSecret) save(KEY_TOTP_SECRET, res.totpSecret)
        return { type: "authenticated", phone }
    } catch (e: unknown) {
        return { type: "error", message: (e as Error).message ?? "Registration failed" }
    }
}

export async function doRecover(phone: string): Promise<AuthState> {
    try {
        const res = await recover(phone)
        save(KEY_PHONE, phone)
        save(KEY_ACCESS_TOKEN, res.accessToken)
        save(KEY_REFRESH_TOKEN, res.refreshToken)
        if (res.totpSecret) save(KEY_TOTP_SECRET, res.totpSecret)
        return { type: "authenticated", phone }
    } catch (e: unknown) {
        return { type: "error", message: (e as Error).message ?? "Recovery failed" }
    }
}

export function clearAuth() {
    remove(KEY_PHONE)
    remove(KEY_ACCESS_TOKEN)
    remove(KEY_REFRESH_TOKEN)
    remove(KEY_TOTP_SECRET)
}

export function logout(): AuthState {
    clearAuth()
    return { type: "unauthenticated" }
}
