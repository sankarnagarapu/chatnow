package org.sankar.chatnow

import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.suspendCancellableCoroutine
import org.sankar.chatnow.auth.BiometricAuth
import java.util.concurrent.Executors
import kotlin.coroutines.resume

class AndroidBiometricAuth(private val activity: FragmentActivity) : BiometricAuth {

    override suspend fun authenticate(reason: String): Boolean = suspendCancellableCoroutine { cont ->
        val executor = Executors.newSingleThreadExecutor()

        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    cont.resume(true)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    cont.resume(false)
                }

                override fun onAuthenticationFailed() {
                    // Do not resume — user can retry
                }
            },
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock ChatNow")
            .setSubtitle(reason)
            .setAllowedAuthenticators(
                androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
                        or androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()

        prompt.authenticate(promptInfo)

        cont.invokeOnCancellation {
            executor.shutdownNow()
        }
    }
}
