package org.sankar.chatnow.chat

import kotlinx.serialization.SerializationException
import org.sankar.chatnow.auth.UserStore
import org.sankar.chatnow.db.DatabaseManager
import org.sankar.chatnow.db.Schema

/**
 * Coordinating service for chat operations — wraps stores and business logic
 * that previously lived in [ChatRoutes].
 *
 * Routes call ChatService methods; ChatService coordinates ConversationStore,
 * MessageStore, WebSocketManager, and UserStore.
 */
class ChatService(
    private val conversationStore: ConversationStore = ConversationStore.Default,
    private val messageStore: MessageStore = MessageStore.Default,
    private val userStore: UserStore = UserStore.Default,
    private val wsManager: WebSocketManager = WebSocketManager,
) {
    // ─── WebSocket ────────────────────────────────────────────────────────────

    fun registerWsSession(phone: String, session: io.ktor.server.websocket.WebSocketServerSession) {
        wsManager.register(phone, session)
    }

    fun unregisterWsSession(phone: String, session: io.ktor.server.websocket.WebSocketServerSession) {
        wsManager.unregister(phone, session)
    }

    suspend fun handleWsFrame(senderPhone: String, text: String) {
        try {
            val frame = WireJson.decodeFromString<WsFrame>(text)
            when (frame.type) {
                "ping" -> {
                    wsManager.sendToUser(senderPhone, WsFrame(type = "pong"))
                }
                "typing" -> {
                    frame.conversationId?.let { convId ->
                        val participants = conversationStore.getParticipantPhones(convId)
                        wsManager.sendToConversation(
                            participantPhones = participants,
                            frame = WsFrame(type = "typing", conversationId = convId, senderPhone = senderPhone),
                            excludePhone = senderPhone,
                        )
                    }
                }
                "mark_read" -> {
                    val convId = frame.conversationId ?: return
                    val msgId = frame.lastReadMessageId ?: return
                    messageStore.markRead(convId, senderPhone, msgId)
                    val participants = conversationStore.getParticipantPhones(convId)
                    wsManager.sendToConversation(
                        participantPhones = participants,
                        frame = WsFrame(type = "message_status", messageId = msgId, senderPhone = senderPhone, status = "read"),
                        excludePhone = senderPhone,
                    )
                }
                "vote" -> {
                    val attachmentId = frame.attachmentId ?: return
                    val options = frame.selectedOptions ?: return
                    messageStore.votePoll(attachmentId, senderPhone, options)
                    val convId = findConversationByAttachment(attachmentId) ?: return
                    val participants = conversationStore.getParticipantPhones(convId)
                    wsManager.sendToConversation(
                        participantPhones = participants,
                        frame = WsFrame(type = "poll_updated", attachmentId = attachmentId, selectedOptions = options, senderPhone = senderPhone),
                        excludePhone = senderPhone,
                    )
                }
            }
        } catch (_: SerializationException) {
            wsManager.sendToUser(senderPhone, WsFrame(type = "error", code = "parse_error", errorMessage = "Invalid frame"))
        }
    }

    // ─── Conversations ────────────────────────────────────────────────────────

    fun getConversations(phone: String): List<ConversationDto> =
        conversationStore.findByPhone(phone)

    suspend fun createConversation(phone: String, participantPhone: String, type: String, name: String?): ConversationDto? {
        if (participantPhone == phone) return null

        if (type == "individual") {
            val existing = conversationStore.findByPhone(phone)
            val duplicate = existing.find { conv ->
                conv.type == "individual" && conv.participants.contains(participantPhone)
            }
            if (duplicate != null) return duplicate
        }

        val conversation = conversationStore.create(
            creatorPhone = phone,
            type = type,
            name = name,
            participantPhone = participantPhone,
        )

        // Notify the other participant via WebSocket
        wsManager.sendToUser(participantPhone, WsFrame(
            type = "conversation_created",
            conversation = conversation,
        ))

        return conversation
    }

    fun getConversation(conversationId: String): ConversationDto? =
        conversationStore.findById(conversationId)

    fun isParticipant(conversationId: String, phone: String): Boolean =
        conversationStore.getParticipantPhones(conversationId).contains(phone)

    fun getConversationParticipants(conversationId: String): List<String> =
        conversationStore.getParticipantPhones(conversationId)

    // ─── Messages ─────────────────────────────────────────────────────────────

    fun getMessages(conversationId: String, beforeId: String?, limit: Int): MessagesResponse {
        val messages = messageStore.getMessages(conversationId, beforeId = beforeId, limit = limit + 1)
        val hasMore = messages.size > limit
        val result = if (hasMore) messages.dropLast(1) else messages
        return MessagesResponse(messages = result, hasMore = hasMore)
    }

    suspend fun sendMessage(
        conversationId: String,
        senderPhone: String,
        text: String?,
        attachments: List<AttachmentPayload>,
        replyToId: String?,
    ): MessageDto? {
        if (text.isNullOrBlank() && attachments.isEmpty()) return null

        val message = messageStore.sendMessage(
            conversationId = conversationId,
            senderPhone = senderPhone,
            text = text,
            attachments = attachments,
            replyToId = replyToId,
        )

        conversationStore.updateTimestamp(conversationId)

        val otherPhones = conversationStore.getParticipantPhones(conversationId).filter { it != senderPhone }
        for (otherPhone in otherPhones) {
            wsManager.sendToUser(otherPhone, WsFrame(type = "new_message", message = message))
            if (wsManager.isConnected(otherPhone)) {
                messageStore.markDelivered(message.id, otherPhone)
                wsManager.sendToUser(
                    senderPhone,
                    WsFrame(type = "message_status", messageId = message.id, senderPhone = otherPhone, status = "delivered"),
                )
            }
        }

        return message
    }

    fun markRead(conversationId: String, phone: String, lastReadMessageId: String) {
        messageStore.markRead(conversationId, phone, lastReadMessageId)
    }

    // ─── Users ────────────────────────────────────────────────────────────────

    fun getUsers(excludePhone: String): List<org.sankar.chatnow.chat.UserProfileDto> =
        userStore.findAll()
            .filter { it.phoneNumber != excludePhone }
            .map { org.sankar.chatnow.chat.UserProfileDto(phoneNumber = it.phoneNumber, displayName = it.displayName) }

    fun searchUsers(query: String, excludePhone: String): List<org.sankar.chatnow.chat.UserProfileDto> =
        userStore.search(query)
            .filter { it.phoneNumber != excludePhone }
            .map { org.sankar.chatnow.chat.UserProfileDto(phoneNumber = it.phoneNumber, displayName = it.displayName) }

    // ─── Private helpers ──────────────────────────────────────────────────────

    private fun findConversationByAttachment(attachmentId: String): String? {
        return DatabaseManager.withConnection { conn ->
            conn.prepareStatement(
                """SELECT m.${Schema.Messages.CONVERSATION_ID}
               FROM ${Schema.Attachments.TABLE} a
               JOIN ${Schema.Messages.TABLE} m ON a.${Schema.Attachments.MESSAGE_ID} = m.${Schema.Messages.ID}
               WHERE a.${Schema.Attachments.ID} = ?"""
            ).use { stmt ->
                stmt.setString(1, attachmentId)
                stmt.executeQuery().use { rs ->
                    if (rs.next()) rs.getString(1) else null
                }
            }
        }
    }
}
