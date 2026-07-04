package org.sankar.chatnow.chat

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

val WireJson: Json = Json {
    classDiscriminator = "type"
    ignoreUnknownKeys = true
    encodeDefaults = true
    isLenient = false
}

@Serializable
sealed interface ClientToServer {
    @Serializable
    @SerialName("subscribe")
    data class Subscribe(
        val conversationId: String,
        val sinceSeq: Long,
    ) : ClientToServer

    @Serializable
    @SerialName("send_message")
    data class SendMessage(
        val clientMessageId: String,
        val conversationId: String,
        val body: String,
        val createdAt: Long,
    ) : ClientToServer

    @Serializable
    @SerialName("mark_read")
    data class MarkRead(
        val conversationId: String,
        val upToSeq: Long,
    ) : ClientToServer
}

@Serializable
sealed interface ServerToClient {
    @Serializable
    @SerialName("ack")
    data class Ack(
        val clientMessageId: String,
        val conversationId: String,
        val serverSeq: Long,
        val serverTs: Long,
    ) : ServerToClient

    @Serializable
    @SerialName("new_message")
    data class NewMessage(
        val id: String,
        val clientMessageId: String? = null,
        val conversationId: String,
        val senderId: String,
        val body: String,
        val serverSeq: Long,
        val serverTs: Long,
    ) : ServerToClient

    @Serializable
    @SerialName("receipt")
    data class Receipt(
        val conversationId: String,
        val userId: String,
        val status: ReceiptStatus,
        val upToSeq: Long,
        val serverTs: Long,
    ) : ServerToClient

    @Serializable
    @SerialName("catch_up_complete")
    data class CatchUpComplete(
        val conversationId: String,
        val latestSeq: Long,
    ) : ServerToClient

    @Serializable
    @SerialName("reject")
    data class Reject(
        val clientMessageId: String,
        val reason: String,
        val message: String? = null,
    ) : ServerToClient
}

@Serializable
enum class ReceiptStatus {
    @SerialName("delivered")
    DELIVERED,

    @SerialName("read")
    READ,
}

object RejectCode {
    const val INVALID_BODY = "invalid_body"
    const val NOT_A_MEMBER = "not_a_member"
    const val CONVERSATION_NOT_FOUND = "conversation_not_found"
    const val RATE_LIMITED = "rate_limited"
    const val PAYLOAD_TOO_LARGE = "payload_too_large"
    const val INTERNAL_ERROR = "internal_error"
}

fun ClientToServer.encode(): String = WireJson.encodeToString<ClientToServer>(this)

fun ServerToClient.encode(): String = WireJson.encodeToString<ServerToClient>(this)

fun decodeClientFrame(text: String): ClientToServer = WireJson.decodeFromString(text)

fun decodeServerFrame(text: String): ServerToClient = WireJson.decodeFromString(text)
