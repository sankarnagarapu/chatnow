package org.sankar.chatnow.auth

import platform.Foundation.NSUserDefaults

/**
 * iOS token storage backed by [NSUserDefaults].
 *
 * ## Security context
 *
 * On a device with a passcode, NSUserDefaults data IS encrypted at rest
 * by iOS's built-in Data Protection (NSFileProtectionCompleteUnlessOpen).
 * The data is stored in the app's sandboxed container which is encrypted
 * when the device is locked.
 *
 * Keychain is strictly more secure because:
 *  - It uses a dedicated encryption key (AES-256) stored in the Secure Enclave
 *  - Data cannot be read from device backups (iCloud/iTunes)
 *  - kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly prevents off-device extraction
 *  - Data persists across app deletion/reinstall
 *
 * ## Keychain TODO
 *
 * The `platform.Security.*` C interop for SecItemAdd/CFDictionaryCreate
 * works for building queries, but reading back CFData requires `__CFData`
 * which is not exposed in Kotlin/Native 2.4.0's CoreFoundation bindings.
 *
 * Recommended migration path:
 *   1. Add a thin Objective-C wrapper (.h/.m) to the iosMain source set.
 *   2. Define a cinterop `.def` file to generate Kotlin bindings.
 *   3. Replace this actual implementation with a class that calls that wrapper.
 *
 * Reference: https://developer.apple.com/documentation/security/keychain_services
 */
actual class TokenStorage actual constructor() {
    private val defaults = NSUserDefaults.standardUserDefaults

    actual fun save(key: String, value: String) {
        defaults.setObject(value, forKey = key)
    }

    actual fun get(key: String): String? {
        return defaults.stringForKey(key)
    }

    actual fun remove(key: String) {
        defaults.removeObjectForKey(key)
    }

    actual fun clear() {
        listOf(KEY_ACCESS_TOKEN, KEY_REFRESH_TOKEN, KEY_TOTP_SECRET, KEY_PHONE)
            .forEach { defaults.removeObjectForKey(it) }
    }
}
