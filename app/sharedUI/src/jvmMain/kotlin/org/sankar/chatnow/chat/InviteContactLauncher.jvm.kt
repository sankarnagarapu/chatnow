package org.sankar.chatnow.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import org.sankar.chatnow.contacts.ContactItem

@Composable
actual fun rememberInviteContactLauncher(): (ContactItem) -> Unit {
    return remember {
        { _: ContactItem -> }
    }
}
