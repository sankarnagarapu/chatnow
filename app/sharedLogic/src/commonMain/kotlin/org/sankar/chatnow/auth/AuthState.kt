package org.sankar.chatnow.auth

/**
 * Represents the current authentication state of the user.
 * Drive the UI by observing this from a ViewModel.
 */
sealed class AuthState {
    /** No credentials on device — show phone input screen. */
    object Unauthenticated : AuthState()

    /** TOTP secret stored on device. Silent login is in progress. */
    data class LoggingIn(val phoneNumber: String) : AuthState()

    /** Stored credentials found — biometric authentication required to unlock. */
    data class BiometricRequired(val phoneNumber: String) : AuthState()

    /** Fully authenticated — show main app. */
    data class Authenticated(val phoneNumber: String) : AuthState()

    /** Something went wrong — [message] is user-facing. */
    data class Error(val message: String, val previous: AuthState = Unauthenticated) : AuthState()
}
