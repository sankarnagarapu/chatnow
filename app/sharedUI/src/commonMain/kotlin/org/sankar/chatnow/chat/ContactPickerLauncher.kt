package org.sankar.chatnow.chat

import androidx.compose.runtime.Composable

/**
 * Platform-specific contact picker that opens the system address book to select a contact.
 *
 * Android: uses [android.content.Intent.ACTION_PICK] with [android.provider.ContactsContract.CommonDataKinds.Phone]
 * JVM: no-op (returns empty contact)
 *
 * @param onContactPicked Called when a contact is selected with the chosen contact's details.
 * @return A lambda that triggers the contact picker when invoked.
 */
@Composable
expect fun rememberContactPickerLauncher(onContactPicked: (AttachmentPayload) -> Unit): () -> Unit
