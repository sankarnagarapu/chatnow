package org.sankar.chatnow.contacts

import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.ContactsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

actual fun createContactReader(): ContactReader? {
    val ctx = ContactReaderAndroid.context ?: return null
    return if (hasReadContactsPermission(ctx)) {
        AndroidContactReader(ctx.contentResolver)
    } else null
}

private fun hasReadContactsPermission(ctx: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= 23) {
        ctx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
    } else {
        true // Permission granted at install time on older versions
    }
}

internal class AndroidContactReader(
    private val contentResolver: ContentResolver,
) : ContactReader {
    override suspend fun readContacts(): List<DeviceContact> = withContext(Dispatchers.IO) {
        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        val contacts = mutableMapOf<String, String>() // normalizedNumber → displayName

        contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext()) {
                val rawNumber = cursor.getString(numIdx) ?: continue
                val name = cursor.getString(nameIdx) ?: "Unknown"
                val normalized = rawNumber.filter { it.isDigit() }
                if (normalized.length >= 10) {
                    // Keep the longest/most complete version of a contact
                    if (normalized !in contacts) {
                        contacts[normalized] = name
                    }
                }
            }
        }

        contacts.map { (normalized, name) ->
            DeviceContact(phoneNumber = normalized, displayName = name)
        }
    }
}

object ContactReaderAndroid {
    internal var context: Context? = null

    /** Call this from your Application.onCreate() once. */
    fun init(appContext: Context) {
        context = appContext.applicationContext
    }
}
