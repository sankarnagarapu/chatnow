package org.sankar.chatnow.auth

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Android implementation using EncryptedSharedPreferences.
 * Data is encrypted with AES-256-GCM, key stored in Android Keystore.
 */
actual class TokenStorage actual constructor() {
    // Context is injected via a companion object initialised in Application.onCreate()
    private val prefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            appContext,
            "chatnow_auth_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    actual fun save(key: String, value: String) = prefs.edit().putString(key, value).apply()
    actual fun get(key: String): String? = prefs.getString(key, null)
    actual fun remove(key: String) = prefs.edit().remove(key).apply()
    actual fun clear() = prefs.edit().clear().apply()

    companion object {
        internal lateinit var appContext: Context
            private set

        /** Call this from your Application.onCreate() once. */
        fun init(context: Context) {
            appContext = context.applicationContext
        }
    }
}
