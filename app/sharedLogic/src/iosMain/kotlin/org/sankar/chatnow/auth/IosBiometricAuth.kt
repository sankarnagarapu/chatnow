package org.sankar.chatnow.auth

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.LocalAuthentication.LAContext
import platform.LocalAuthentication.LAPolicyDeviceOwnerAuthenticationWithBiometrics
import kotlin.coroutines.resume

@OptIn(ExperimentalForeignApi::class)
class IosBiometricAuth : BiometricAuth {

    override suspend fun authenticate(reason: String): Boolean = suspendCancellableCoroutine { cont ->
        val context = LAContext()

        // Check Face ID / Touch ID availability (pass null to skip error details).
        if (!context.canEvaluatePolicy(LAPolicyDeviceOwnerAuthenticationWithBiometrics, error = null)) {
            cont.resume(false)
            return@suspendCancellableCoroutine
        }

        context.evaluatePolicy(
            LAPolicyDeviceOwnerAuthenticationWithBiometrics,
            localizedReason = reason,
        ) { success, _ ->
            cont.resume(success)
        }
    }
}
