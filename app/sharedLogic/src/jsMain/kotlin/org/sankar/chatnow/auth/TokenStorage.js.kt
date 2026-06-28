package org.sankar.chatnow.auth

import kotlinx.browser.sessionStorage
import org.w3c.dom.get
import org.w3c.dom.set

/**
 * JS/Web implementation using sessionStorage.
 * Data is cleared when the browser tab is closed — this is intentional for security.
 * On the web, users go through the Telegram bootstrap flow every session since
 * no persistent secret can be safely stored in the browser.
 */
actual class TokenStorage actual constructor() {
    actual fun save(key: String, value: String) { sessionStorage[key] = value }
    actual fun get(key: String): String? = sessionStorage[key]
    actual fun remove(key: String) { sessionStorage.removeItem(key) }
    actual fun clear() { sessionStorage.clear() }
}
