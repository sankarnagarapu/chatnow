package org.sankar.chatnow

import android.app.Activity
import android.content.IntentSender
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.google.android.gms.auth.api.identity.GetPhoneNumberHintIntentRequest
import com.google.android.gms.auth.api.identity.Identity

/**
 * Returns a callback suitable for [App.onPhoneHint].
 *
 * When invoked, it launches the Play Services Phone Number Hint bottom sheet.
 * The user's selected number is delivered both to [onHintResult] (for the
 * Android host) and back to the shared composable (to fill the text field).
 */
@Composable
fun rememberPhoneHintLauncher(
    onHintResult: (String) -> Unit,
): (onResult: (String) -> Unit) -> Unit {
    val context = LocalContext.current
    val activity = context as? ComponentActivity ?: return {}

    val sharedCallback = remember { mutableStateOf<(String) -> Unit>({}) }

    val launcher = remember(activity) {
        // Create a launcher contract that we'll pair with the composable's
        // rememberLauncherForActivityResult below.
        ActivityResultContracts.StartIntentSenderForResult()
    }

    val resultLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = launcher
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            try {
                val phoneNumber = Identity
                    .getSignInClient(activity)
                    .getPhoneNumberFromIntent(result.data)

                onHintResult(phoneNumber)
                sharedCallback.value(phoneNumber)
            } catch (e: Exception) {
                Log.e("PhoneHint", "Failed to parse phone number: ${e.message}")
            }
        }
    }

    return { onResult ->
        sharedCallback.value = onResult
        val request = GetPhoneNumberHintIntentRequest.builder().build()

        Identity.getSignInClient(activity)
            .getPhoneNumberHintIntent(request)
            .addOnSuccessListener { pendingIntent ->
                try {
                    val intentSenderRequest = IntentSenderRequest
                        .Builder(pendingIntent.intentSender)
                        .build()
                    resultLauncher.launch(intentSenderRequest)
                } catch (e: IntentSender.SendIntentException) {
                    Log.e("PhoneHint", "Failed to launch hint: ${e.message}")
                }
            }
            .addOnFailureListener { e ->
                Log.e("PhoneHint", "Phone number hint not available: ${e.message}")
            }
    }
}
