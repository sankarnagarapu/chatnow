package org.sankar.chatnow.chat

import androidx.compose.runtime.Composable

@Composable
expect fun rememberContactsPermissionRequester(onResult: (Boolean) -> Unit): () -> Unit
