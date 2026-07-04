package org.sankar.chatnow.chat

import android.app.Activity
import android.content.Intent
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun rememberContactPickerLauncher(onContactPicked: (AttachmentPayload) -> Unit): () -> Unit {
    val context = LocalContext.current

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { contactUri ->
                // Get display name
                val nameCursor = context.contentResolver.query(
                    contactUri,
                    arrayOf(
                        ContactsContract.Contacts.DISPLAY_NAME,
                        ContactsContract.Contacts._ID,
                    ),
                    null, null, null
                )
                val name = nameCursor?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) ?: "" else ""
                } ?: ""

                val contactId = nameCursor?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val id = cursor.getString(1)
                        cursor.close()
                        id
                    } else ""
                } ?: ""

                // Get first phone number
                val phoneCursor = context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                    "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
                    arrayOf(contactId),
                    null
                )
                val phone = phoneCursor?.use { pc ->
                    if (pc.moveToFirst()) pc.getString(0) ?: "" else ""
                } ?: ""

                if (name.isNotEmpty() || phone.isNotEmpty()) {
                    onContactPicked(AttachmentPayload.Contact(phoneNumber = phone, displayName = name))
                }
            }
        }
    }

    return remember(context) { {
        val intent = Intent(Intent.ACTION_PICK).apply {
            type = ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE
        }
        launcher.launch(intent)
    } }
}
