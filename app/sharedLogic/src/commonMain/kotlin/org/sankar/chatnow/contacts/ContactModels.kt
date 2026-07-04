package org.sankar.chatnow.contacts

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A contact from the device's address book.
 */
@Serializable
data class DeviceContact(
    @SerialName("phoneNumber") val phoneNumber: String,
    @SerialName("displayName") val displayName: String,
)

/**
 * A device contact merged with registration status from the server.
 */
@Serializable
data class ContactItem(
    @SerialName("phoneNumber") val phoneNumber: String,
    @SerialName("displayName") val displayName: String,
    @SerialName("isRegistered") val isRegistered: Boolean,
)
