package org.sankar.chatnow.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@Composable
actual fun rememberContactsPermissionRequester(onResult: (Boolean) -> Unit): () -> Unit {
    return remember(onResult) {
        { onResult(false) }
    }
}
