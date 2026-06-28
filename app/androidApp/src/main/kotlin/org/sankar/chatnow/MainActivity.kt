package org.sankar.chatnow

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import androidx.fragment.app.FragmentActivity

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            val biometricAuth = remember(this) { AndroidBiometricAuth(this) }
            val onPhoneHint = rememberPhoneHintLauncher { /* optional: android-side callback */ }
            App(biometricAuth = biometricAuth, onPhoneHint = onPhoneHint)
        }
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    App()
}
