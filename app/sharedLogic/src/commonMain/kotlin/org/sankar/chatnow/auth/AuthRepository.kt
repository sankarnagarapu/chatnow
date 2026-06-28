package org.sankar.chatnow.auth

import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json

/**
 * Single source of truth for all authentication operations.
 *
 * Typical lifecycle:
 *  1. First launch: [startAuth] → no stored secret → returns [AuthState.Unauthenticated]
 *  2. User enters phone → [register] → stores tokens + TOTP secret → returns [AuthState.Authenticated]
 *  3. Subsequent launches: [startAuth] → secret found → [silentLogin] → returns [AuthState.Authenticated]
 */
class AuthRepository(
    private val serverUrl: String,
    private val storage: TokenStorage = TokenStorage(),
    private val client: HttpClient = defaultClient(),
) {
    companion object {
        /** Default shared HttpClient used when no custom engine is provided. */
        fun defaultClient(): HttpClient = HttpClient {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true })
            }
            install(HttpTimeout) {
                requestTimeoutMillis = 30_000
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 15_000
            }
        }
    }

    // ─── Startup ──────────────────────────────────────────────────────────────

    /**
     * Call this on app start. Returns the initial auth state:
     * - [AuthState.Authenticated] if a valid access token exists (or was refreshed)
     * - [AuthState.LoggingIn] if a TOTP secret exists — triggers silent login
     * - [AuthState.Unauthenticated] if no credentials exist
     */
    suspend fun startAuth(): AuthState {
        val phone = storage.get(KEY_PHONE) ?: return AuthState.Unauthenticated
        val accessToken = storage.get(KEY_ACCESS_TOKEN)

        // Try using existing access token
        if (accessToken != null) {
            return AuthState.Authenticated(phone)
        }

        // Try refreshing with refresh token
        val refreshToken = storage.get(KEY_REFRESH_TOKEN)
        if (refreshToken != null) {
            val refreshed = refresh(refreshToken)
            if (refreshed) return AuthState.Authenticated(phone)
        }

        // Try silent TOTP login
        val totpSecret = storage.get(KEY_TOTP_SECRET)
        if (totpSecret != null) {
            return silentLogin(phone, totpSecret)
        }

        return AuthState.Unauthenticated
    }

    // ─── Registration (new user) ───────────────────────────────────────────────

    /**
     * Register a new user. On success, stores tokens and TOTP secret,
     * then returns [AuthState.Authenticated].
     */
    suspend fun register(phoneNumber: String): AuthState {
        return try {
            val response = client.post("$serverUrl/auth/register") {
                contentType(ContentType.Application.Json)
                setBody(RegisterRequest(phoneNumber))
            }
            when (response.status) {
                HttpStatusCode.OK -> {
                    val auth = response.body<AuthResponse>()
                    storage.save(KEY_PHONE, phoneNumber)
                    storage.save(KEY_ACCESS_TOKEN, auth.accessToken)
                    storage.save(KEY_REFRESH_TOKEN, auth.refreshToken)
                    auth.totpSecret?.let { storage.save(KEY_TOTP_SECRET, it) }
                    AuthState.Authenticated(phoneNumber)
                }
                HttpStatusCode.Conflict -> AuthState.Error(
                    "This number is already registered. Use recovery instead.",
                    AuthState.Unauthenticated,
                )
                else -> AuthState.Error("Registration failed. Please try again.", AuthState.Unauthenticated)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AuthState.Error("Network error: ${e.message}", AuthState.Unauthenticated)
        }
    }

    // ─── Silent TOTP login ────────────────────────────────────────────────────

    /**
     * Generate TOTP code on-device and authenticate silently.
     * No user interaction required.
     */
    suspend fun silentLogin(phoneNumber: String, totpSecret: String): AuthState {
        return try {
            val otp = TotpGenerator.generate(totpSecret)
            val response = client.post("$serverUrl/auth/login") {
                contentType(ContentType.Application.Json)
                setBody(LoginRequest(phoneNumber, otp))
            }
            if (response.status == HttpStatusCode.OK) {
                val auth = response.body<AuthResponse>()
                storage.save(KEY_ACCESS_TOKEN, auth.accessToken)
                storage.save(KEY_REFRESH_TOKEN, auth.refreshToken)
                AuthState.Authenticated(phoneNumber)
            } else {
                // TOTP failed — could be clock skew or rotated secret; clear and start fresh
                storage.clear()
                AuthState.Unauthenticated
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AuthState.Error("Network error during login: ${e.message}", AuthState.Unauthenticated)
        }
    }

    // ─── Recovery (new device / reinstall) ───────────────────────────────────

    /**
     * Start device recovery. On success, rotates the TOTP secret on the server
     * and returns new tokens + secret to the client.
     */
    suspend fun recover(phoneNumber: String): AuthState {
        return try {
            val response = client.post("$serverUrl/auth/recover") {
                contentType(ContentType.Application.Json)
                setBody(RecoverRequest(phoneNumber))
            }
            when (response.status) {
                HttpStatusCode.OK -> {
                    val auth = response.body<AuthResponse>()
                    storage.save(KEY_PHONE, phoneNumber)
                    storage.save(KEY_ACCESS_TOKEN, auth.accessToken)
                    storage.save(KEY_REFRESH_TOKEN, auth.refreshToken)
                    auth.totpSecret?.let { storage.save(KEY_TOTP_SECRET, it) }
                    AuthState.Authenticated(phoneNumber)
                }
                HttpStatusCode.NotFound -> AuthState.Error(
                    "No account found for this number.",
                    AuthState.Unauthenticated,
                )
                else -> AuthState.Error("Recovery failed. Please try again.", AuthState.Unauthenticated)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            AuthState.Error("Network error: ${e.message}", AuthState.Unauthenticated)
        }
    }

    // ─── Token refresh ────────────────────────────────────────────────────────

    private suspend fun refresh(refreshToken: String): Boolean {
        return try {
            val response = client.post("$serverUrl/auth/refresh") {
                contentType(ContentType.Application.Json)
                setBody(RefreshRequest(refreshToken))
            }
            if (response.status == HttpStatusCode.OK) {
                val auth = response.body<AuthResponse>()
                storage.save(KEY_ACCESS_TOKEN, auth.accessToken)
                storage.save(KEY_REFRESH_TOKEN, auth.refreshToken)
                true
            } else {
                storage.clear()
                false
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            false
        }
    }

    // ─── Session utilities ────────────────────────────────────────────────────

    fun getAccessToken(): String? = storage.get(KEY_ACCESS_TOKEN)
    fun isLoggedIn(): Boolean = storage.get(KEY_PHONE) != null
    fun hasStoredCredentials(): Boolean = storage.get(KEY_PHONE) != null
    fun getStoredPhone(): String? = storage.get(KEY_PHONE)
    fun getStoredTotpSecret(): String? = storage.get(KEY_TOTP_SECRET)

    fun logout() {
        storage.clear()
    }
}
