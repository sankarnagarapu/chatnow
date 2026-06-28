package org.sankar.chatnow.auth

/**
 * JVM/Desktop implementation — in-memory only.
 * Suitable for development and testing.
 * For a production desktop app, replace with OS keyring access
 * (e.g. via secret-service on Linux, Keychain on macOS, DPAPI on Windows).
 */
actual class TokenStorage actual constructor() {
    private val store = mutableMapOf<String, String>()

    actual fun save(key: String, value: String) { store[key] = value }
    actual fun get(key: String): String? = store[key]
    actual fun remove(key: String) { store.remove(key) }
    actual fun clear() { store.clear() }
}
