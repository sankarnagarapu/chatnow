package org.sankar.chatnow.back

import androidx.compose.runtime.Composable

/** Desktop has no system back button — no-op. */
@Composable
actual fun SystemBackHandler(enabled: Boolean, onBack: () -> Unit) {
    // no-op
}
