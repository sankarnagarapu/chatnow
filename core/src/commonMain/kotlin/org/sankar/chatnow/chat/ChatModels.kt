package org.sankar.chatnow.chat

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ─── Conversation ─────────────────────────────────────────────────────────────

@Serializable
data class ConversationDto(
    @SerialName("id") val id: String,
    @SerialName("type") val type: String, // "individual" | "group"
    @SerialName("name") val name: String? = null,
    @SerialName("participants") val participants: List<String> = emptyList(),
    @SerialName("lastMessage") val lastMessage: MessageDto? = null,
    @SerialName("unreadCount") val unreadCount: Int = 0,
    @SerialName("createdAt") val createdAt: String,
    @SerialName("updatedAt") val updatedAt: String,
)

@Serializable
data class CreateConversationRequest(
    @SerialName("participantPhone") val participantPhone: String,
    @SerialName("type") val type: String = "individual",
    @SerialName("name") val name: String? = null,
)

@Serializable
data class ConversationListResponse(
    @SerialName("conversations") val conversations: List<ConversationDto>,
)

// ─── Messages ─────────────────────────────────────────────────────────────────

@Serializable
data class MessageDto(
    @SerialName("id") val id: String,
    @SerialName("conversationId") val conversationId: String,
    @SerialName("senderPhone") val senderPhone: String,
    @SerialName("text") val text: String? = null,
    @SerialName("attachments") val attachments: List<AttachmentDto> = emptyList(),
    @SerialName("replyToId") val replyToId: String? = null,
    @SerialName("createdAt") val createdAt: String,
    @SerialName("editedAt") val editedAt: String? = null,
    @SerialName("deletedAt") val deletedAt: String? = null,
    @SerialName("status") val status: MessageStatusDto? = null,
)

@Serializable
data class SendMessageRequest(
    @SerialName("text") val text: String? = null,
    @SerialName("attachments") val attachments: List<AttachmentPayload> = emptyList(),
    @SerialName("replyToId") val replyToId: String? = null,
)

@Serializable
data class MessagesResponse(
    @SerialName("messages") val messages: List<MessageDto>,
    @SerialName("hasMore") val hasMore: Boolean,
)

// ─── Attachments ──────────────────────────────────────────────────────────────

@Serializable
data class AttachmentDto(
    @SerialName("id") val id: String,
    @SerialName("type") val type: String, // "location" | "contact" | "poll"
    @SerialName("payload") val payload: AttachmentPayload,
)

@Serializable
sealed class AttachmentPayload {
    @Serializable
    @SerialName("location")
    data class Location(
        @SerialName("latitude") val latitude: Double,
        @SerialName("longitude") val longitude: Double,
        @SerialName("name") val name: String? = null,
        @SerialName("address") val address: String? = null,
    ) : AttachmentPayload()

    @Serializable
    @SerialName("contact")
    data class Contact(
        @SerialName("phoneNumber") val phoneNumber: String,
        @SerialName("displayName") val displayName: String,
    ) : AttachmentPayload()

    @Serializable
    @SerialName("poll")
    data class Poll(
        @SerialName("question") val question: String,
        @SerialName("options") val options: List<String>,
        @SerialName("isMultipleChoice") val isMultipleChoice: Boolean = false,
        @SerialName("votes") val votes: Map<String, List<Int>> = emptyMap(),
    ) : AttachmentPayload()
}

// ─── Message Status ───────────────────────────────────────────────────────────

@Serializable
data class MessageStatusDto(
    @SerialName("messageId") val messageId: String,
    @SerialName("phoneNumber") val phoneNumber: String,
    @SerialName("status") val status: String, // "sent" | "delivered" | "read"
    @SerialName("readAt") val readAt: String? = null,
)

@Serializable
data class MarkReadRequest(
    @SerialName("lastReadMessageId") val lastReadMessageId: String,
)

// ─── Users / Contacts ─────────────────────────────────────────────────────────

@Serializable
data class UserProfileDto(
    @SerialName("phoneNumber") val phoneNumber: String,
    @SerialName("displayName") val displayName: String? = null,
)

@Serializable
data class UserListResponse(
    @SerialName("users") val users: List<UserProfileDto>,
)

// ─── Poll Vote ────────────────────────────────────────────────────────────────

@Serializable
data class PollVoteRequest(
    @SerialName("selectedOptions") val selectedOptions: List<Int>,
)

// ─── WebSocket Frames ─────────────────────────────────────────────────────────

@Serializable
data class WsFrame(
    @SerialName("type") val type: String,
    // Inbound (client → server)
    @SerialName("conversationId") val conversationId: String? = null,
    @SerialName("text") val text: String? = null,
    @SerialName("attachments") val attachments: List<AttachmentPayload>? = null,
    @SerialName("replyToId") val replyToId: String? = null,
    @SerialName("lastReadMessageId") val lastReadMessageId: String? = null,
    @SerialName("attachmentId") val attachmentId: String? = null,
    @SerialName("selectedOptions") val selectedOptions: List<Int>? = null,
    // Outbound (server → client)
    @SerialName("message") val message: MessageDto? = null,
    @SerialName("senderPhone") val senderPhone: String? = null,
    @SerialName("status") val status: String? = null,
    @SerialName("messageId") val messageId: String? = null,
    @SerialName("code") val code: String? = null,
    @SerialName("errorMessage") val errorMessage: String? = null,
    @SerialName("conversation") val conversation: ConversationDto? = null,
)
