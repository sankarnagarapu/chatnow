package org.sankar.chatnow.contacts

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Contacts.*
import platform.Foundation.NSError
import kotlin.coroutines.resume

@OptIn(ExperimentalForeignApi::class)
actual fun createContactReader(): ContactReader? = IosContactReader()

@OptIn(ExperimentalForeignApi::class)
@Suppress("UNCHECKED_CAST")
internal class IosContactReader : ContactReader {
    override suspend fun readContacts(): List<DeviceContact> = suspendCancellableCoroutine { cont ->
        val store = CNContactStore()
        store.requestAccessForEntityType(CNEntityType.CNEntityTypeContacts) { granted, _ ->
            if (!granted) {
                cont.resume(emptyList())
                return@requestAccessForEntityType
            }

            val keys = listOf(
                CNContactGivenNameKey,
                CNContactFamilyNameKey,
                CNContactPhoneNumbersKey,
            )
            val request = CNContactFetchRequest(keysToFetch = keys)
            val contacts = mutableMapOf<String, String>()

            memScoped {
                val error = alloc<ObjCObjectVar<NSError?>>()
                try {
                    store.enumerateContactsWithFetchRequest(
                        fetchRequest = request,
                        error = error.ptr,
                    ) { contact, _ ->
                        val c = contact ?: return@enumerateContactsWithFetchRequest
                        val firstName = c.givenName
                        val lastName = c.familyName
                        val name = buildString {
                            append(firstName)
                            if (firstName.isNotEmpty() && lastName.isNotEmpty()) append(" ")
                            append(lastName)
                        }.trim().ifEmpty { "Unknown" }

                        for (labeledValue in c.phoneNumbers as List<CNLabeledValue>) {
                            val cnPhone = labeledValue.value as? CNPhoneNumber ?: continue
                            val rawNumber = cnPhone.stringValue
                            val normalized = rawNumber.filter { it.isDigit() }
                            if (normalized.length >= 10 && normalized !in contacts) {
                                contacts[normalized] = name
                            }
                        }
                    }
                    cont.resume(contacts.map { (normalized, name) ->
                        DeviceContact(phoneNumber = normalized, displayName = name)
                    })
                } catch (_: Exception) {
                    cont.resume(emptyList())
                }
            }
        }
    }
}
