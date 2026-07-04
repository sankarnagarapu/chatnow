package org.sankar.chatnow.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/** Desktop has no system contact picker — no-op. */
@Composable
actual fun rememberContactPickerLauncher(onContactPicked: (AttachmentPayload) -> Unit): () -> Unit {
    return remember(onContactPicked) { {} }
}
