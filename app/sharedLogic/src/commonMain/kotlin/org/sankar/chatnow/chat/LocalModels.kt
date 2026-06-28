package org.sankar.chatnow.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import org.sankar.chatnow.chat.AttachmentDto
import org.sankar.chatnow.chat.MessageDto
import org.sankar.chatnow.chat.MessageStatusDto

enum class DeliveryStatus(val serverName: String) {
    NOT_SENT("not_sent"),
    SENT("sent"),
    DELIVERED("delivered"),
    SEEN("read");

    companion object {
        fun fromServerString(s: String): DeliveryStatus = when (s) {
            "not_sent" -> NOT_SENT
            "sent" -> SENT
            "delivered" -> DELIVERED
            "read" -> SEEN
            else -> SENT
        }
    }
}

data class LocalMessage(
    val localId: String,
    val serverId: String? = null,
    val conversationId: String,
    val senderPhone: String,
    val text: String? = null,
    val replyToLocalId: String? = null,
    val replyToServerId: String? = null,
    val status: DeliveryStatus = DeliveryStatus.NOT_SENT,
    val createdAt: String,
    val editedAt: String? = null,
    val deletedAt: String? = null,
    val attachments: List<AttachmentDto> = emptyList(),
    val sendError: String? = null,
    val createdAtEpoch: Long,
)

private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/** Convert the SQLDelight-generated row to our domain type. */
internal fun org.sankar.chatnow.db.LocalMessage.toLocalMessage(): LocalMessage {
    return LocalMessage(
        localId = local_id,
        serverId = server_id,
        conversationId = conversation_id,
        senderPhone = sender_phone,
        text = text_content,
        replyToLocalId = reply_to_local_id,
        replyToServerId = reply_to_server_id,
        status = DeliveryStatus.fromServerString(status),
        createdAt = created_at,
        editedAt = edited_at,
        deletedAt = deleted_at,
        attachments = parseAttachments(attachments_json),
        sendError = send_error,
        createdAtEpoch = created_at_epoch,
    )
}

/** Convert domain type to SQLDelight parameters. */
internal fun LocalMessage.toDbParams(): org.sankar.chatnow.db.LocalMessage {
    return org.sankar.chatnow.db.LocalMessage(
        local_id = localId,
        server_id = serverId,
        conversation_id = conversationId,
        sender_phone = senderPhone,
        text_content = text,
        reply_to_local_id = replyToLocalId,
        reply_to_server_id = replyToServerId,
        status = status.serverName,
        created_at = createdAt,
        edited_at = editedAt,
        deleted_at = deletedAt,
        attachments_json = serializeAttachments(attachments),
        send_error = sendError,
        created_at_epoch = createdAtEpoch,
    )
}

/** Convert server MessageDto to local type for WS-received messages. */
fun MessageDto.toLocalMessage(): LocalMessage {
    return LocalMessage(
        localId = id, // Use server ID as local ID since it's from the server
        serverId = id,
        conversationId = conversationId,
        senderPhone = senderPhone,
        text = text,
        replyToServerId = replyToId,
        replyToLocalId = null,
        status = status?.let { DeliveryStatus.fromServerString(it.status) } ?: DeliveryStatus.SENT,
        createdAt = createdAt,
        editedAt = editedAt,
        deletedAt = deletedAt,
        attachments = attachments,
        createdAtEpoch = parseIsoInstant(createdAt),
    )
}

/** Generate a random UUID string for local IDs. */
fun generateLocalId(): String = kotlinx.datetime.Clock.System.now().toEpochMilliseconds().toString() +
    "-" + (1000000..9999999).random().toString()

private fun parseIsoInstant(iso: String): Long {
    return try {
        kotlinx.datetime.Instant.parse(iso).toEpochMilliseconds()
    } catch (_: Exception) {
        0L
    }
}

private fun parseAttachments(jsonStr: String): List<AttachmentDto> {
    return try {
        json.decodeFromString<List<AttachmentDto>>(jsonStr)
    } catch (_: Exception) {
        emptyList()
    }
}

private fun serializeAttachments(attachments: List<AttachmentDto>): String {
    return json.encodeToString(attachments)
}
