package org.sankar.chatnow.theme

import org.sankar.chatnow.auth.TokenStorage

/**
 * Persists and resolves the user's theme preference.
 *
 * Persistence is delegated to [TokenStorage], which is already encrypted
 * on Android (EncryptedSharedPreferences) and does NSUserDefaults on iOS.
 */
class ThemeManager(private val storage: TokenStorage = TokenStorage()) {

    private companion object {
        private const val KEY_THEME_MODE = "theme_mode"
    }

    fun getMode(): ThemeMode {
        val raw = storage.get(KEY_THEME_MODE)
        return ThemeMode.entries.firstOrNull { it.key == raw } ?: ThemeMode.DEVICE
    }

    fun setMode(mode: ThemeMode) {
        storage.save(KEY_THEME_MODE, mode.key)
    }

    /**
     * Returns true if the user should see a dark UI, false for light.
     * Follows the system when preference is DEVICE.
     */
    fun isDarkTheme(systemDark: Boolean): Boolean = when (getMode()) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.DEVICE -> systemDark
    }
}
