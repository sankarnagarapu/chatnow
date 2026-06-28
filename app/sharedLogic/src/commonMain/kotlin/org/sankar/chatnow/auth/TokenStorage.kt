package org.sankar.chatnow.auth

/**
 * Platform-specific secure token storage.
 * Implementations use OS-level encrypted storage:
 *   - Android: EncryptedSharedPreferences
 *   - iOS: Keychain (Security.framework)
 *   - JVM/Desktop: in-memory (replace with OS keyring for production)
 *   - JS/Web: sessionStorage (ephemeral — Telegram bootstrap required on every session)
 */
expect class TokenStorage() {
    fun save(key: String, value: String)
    fun get(key: String): String?
    fun remove(key: String)
    fun clear()
}

// Storage keys used by AuthRepository
internal const val KEY_ACCESS_TOKEN = "auth_access_token"
internal const val KEY_REFRESH_TOKEN = "auth_refresh_token"
internal const val KEY_TOTP_SECRET = "auth_totp_secret"
internal const val KEY_PHONE = "auth_phone"
