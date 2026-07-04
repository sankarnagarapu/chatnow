package org.sankar.chatnow.auth

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Platform-agnostic auth state machine.
 *
 * Exposes the same auth flow to both Android (via [org.sankar.chatnow.auth.AuthViewModel])
 * and iOS (via SwiftUI [ObservableObject] observing the [StateFlow]).
 *
 * iOS clients use SKIE to consume:
 *  - [state] as an `AsyncSequence` (`for await` loop)
 *  - [isLoading] as an `AsyncSequence`
 *  - All `suspend` functions as Swift `async` functions
 *  - [AuthState] via `onEnum(of:)` for exhaustive switch
 */
class AuthStore(
    private val repository: AuthRepository,
    private val biometricAuth: BiometricAuth? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
) {
    constructor(
        repository: AuthRepository,
        biometricAuth: BiometricAuth?,
    ) : this(
        repository = repository,
        biometricAuth = biometricAuth,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    )

    private val _state = MutableStateFlow<AuthState>(AuthState.Unauthenticated)
    val state: StateFlow<AuthState> = _state.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    /** Kick off auth on app start. Call from the platform entry point. */
    fun start() {
        scope.launch {
            _isLoading.value = true
            if (repository.hasStoredCredentials()) {
                val phone = repository.getStoredPhone()!!
                _state.value = if (biometricAuth != null) {
                    AuthState.BiometricRequired(phone)
                } else {
                    repository.startAuth()
                }
            } else {
                _state.value = AuthState.Unauthenticated
            }
            _isLoading.value = false
        }
    }

    /** User tapped "Sign in" on the biometric prompt. */
    fun authenticateWithBiometrics() {
        scope.launch {
            _isLoading.value = true
            val allowed = biometricAuth?.authenticate("Unlock ChatNow to sign in") ?: false
            _state.value = if (allowed) repository.startAuth() else AuthState.Unauthenticated
            _isLoading.value = false
        }
    }

    /** User submitted a phone number (register or recover). */
    fun submitPhone(phone: String, isRecovery: Boolean) {
        scope.launch {
            _isLoading.value = true
            _state.value = if (isRecovery) {
                repository.recover(phone)
            } else {
                repository.register(phone)
            }
            _isLoading.value = false
        }
    }

    /** User tapped "Use a different account". */
    fun goBack() {
        _state.value = AuthState.Unauthenticated
    }

    /** User tapped "Log out". */
    fun logout() {
        repository.logout()
        _state.value = AuthState.Unauthenticated
    }
}
