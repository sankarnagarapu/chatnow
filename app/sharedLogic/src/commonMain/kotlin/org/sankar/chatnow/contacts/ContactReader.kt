package org.sankar.chatnow.contacts

/**
 * Platform-agnostic interface for reading contacts from the device's address book.
 *
 * Android: uses [android.content.ContentResolver] to query [android.provider.ContactsContract.CommonDataKinds.Phone]
 * iOS: uses [Contacts.CNContactStore] to fetch contacts
 * JVM/JS: returns empty list (no system address book available)
 */
interface ContactReader {
    /**
     * Read all contacts from the device address book.
     * Returns an empty list if permission is denied or no contacts are available.
     */
    suspend fun readContacts(): List<DeviceContact>
}

/**
 * Factory function to create a platform-specific [ContactReader].
 *
 * Returns null on platforms without a system address book (JVM desktop, JS).
 */
expect fun createContactReader(): ContactReader?
