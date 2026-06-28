package org.sankar.chatnow.auth

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Android ViewModel bridge — delegates to [AuthStore] so the same shared logic
 * is used on both Android and iOS.
 */
class AuthViewModel(
    repository: AuthRepository,
    biometricAuth: BiometricAuth? = null,
) : ViewModel() {

    private val store = AuthStore(repository, biometricAuth)

    val state: StateFlow<AuthState> = store.state
    val isLoading: StateFlow<Boolean> = store.isLoading

    init { store.start() }

    fun authenticateWithBiometrics() = store.authenticateWithBiometrics()
    fun submitPhone(phone: String, isRecovery: Boolean) = store.submitPhone(phone, isRecovery)
    fun goBack() = store.goBack()
    fun logout() = store.logout()
}
