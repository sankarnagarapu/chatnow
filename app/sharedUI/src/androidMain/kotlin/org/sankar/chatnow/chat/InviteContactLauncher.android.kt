package org.sankar.chatnow.chat

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import org.sankar.chatnow.contacts.ContactItem

@Composable
actual fun rememberInviteContactLauncher(): (ContactItem) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { contact ->
            val inviteText = "Join me on ChatNow: ${contact.displayName}"
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, inviteText)
            }
            context.startActivity(Intent.createChooser(intent, "Invite to ChatNow"))
        }
    }
}
