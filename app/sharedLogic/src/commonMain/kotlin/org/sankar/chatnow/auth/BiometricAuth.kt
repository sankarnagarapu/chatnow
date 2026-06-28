package org.sankar.chatnow.auth

/**
 * Platform-agnostic biometric authentication interface.
 *
 * Android: uses [androidx.biometric.BiometricPrompt]
 * iOS: uses LocalAuthentication.framework (LAContext.evaluatePolicy)
 */
interface BiometricAuth {
    /**
     * Prompt the user for fingerprint / face unlock.
     * @param reason The system dialog message (e.g. "Unlock ChatNow to sign in").
     * @return true if the user authenticated successfully, false otherwise.
     */
    suspend fun authenticate(reason: String): Boolean
}
