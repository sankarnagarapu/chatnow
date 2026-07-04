package org.sankar.chatnow.chat

import androidx.compose.runtime.Composable
import org.sankar.chatnow.contacts.ContactItem

@Composable
expect fun rememberInviteContactLauncher(): (ContactItem) -> Unit
