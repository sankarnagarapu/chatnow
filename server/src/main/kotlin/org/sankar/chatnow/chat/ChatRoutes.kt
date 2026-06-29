package org.sankar.chatnow.chat

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlinx.serialization.json.Json
import org.sankar.chatnow.auth.JwtService

private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

fun Route.chatRoutes(jwtService: JwtService) {

    // ─── WebSocket endpoint ─────────────────────────────────────────────────
    webSocket("/ws/chat") {
        val token = call.request.queryParameters["token"]
        if (token == null) {
            close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Missing token"))
            return@webSocket
        }

        val phone = jwtService.validateAccessToken(token)
        if (phone == null) {
            close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Invalid token"))
            return@webSocket
        }

        WebSocketManager.register(phone, this)
        try {
            for (frame in incoming) {
                if (frame is Frame.Text) {
                    val text = frame.readText()
                    handleWebSocketMessage(phone, text)
                }
            }
        } catch (_: Exception) {
            // Connection closed (normal cleanup)
        } finally {
            WebSocketManager.unregister(phone, this)
        }
    }

    // ─── All REST endpoints below require JWT auth ─────────────────────────
    authenticate("jwt-auth") {

        // ── Conversations ───────────────────────────────────────────────────

        /** List user's conversations (with last message, unread count). */
        get("/api/conversations") {
            val phone = call.phone()
            val conversations = ConversationStore.findByPhone(phone)
            call.respond(HttpStatusCode.OK, ConversationListResponse(conversations))
        }

        /** Create a new conversation (1:1 for now). */
        post("/api/conversations") {
            val phone = call.phone()
            val body = runCatching { call.receive<CreateConversationRequest>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid request body"))

            if (body.participantPhone == phone) {
                return@post call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Cannot create conversation with yourself"))
            }

            // Check if there's already an individual conversation between these two users
            if (body.type == "individual") {
                val existing = ConversationStore.findByPhone(phone)
                val duplicate = existing.find { conv ->
                    conv.type == "individual" && conv.participants.contains(body.participantPhone)
                }
                if (duplicate != null) {
                    return@post call.respond(HttpStatusCode.OK, duplicate)
                }
            }

            val conversation = ConversationStore.create(
                creatorPhone = phone,
                type = body.type,
                name = body.name,
                participantPhone = body.participantPhone,
            )

            // Notify the other participant via WebSocket
            WebSocketManager.sendToUser(body.participantPhone, WsFrame(
                type = "conversation_created",
                conversation = conversation,
            ))

            call.respond(HttpStatusCode.OK, conversation)
        }

        /** Get a single conversation by ID. */
        get("/api/conversations/{id}") {
            val phone = call.phone()
            val conversationId = call.parameters["id"] ?: return@get call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Missing conversation ID"))
            val conversation = ConversationStore.findById(conversationId)
                ?: return@get call.respond(HttpStatusCode.NotFound, mapOf("error" to "Conversation not found"))

            if (!conversation.participants.contains(phone)) {
                return@get call.respond(HttpStatusCode.Forbidden, mapOf("error" to "Not a participant"))
            }

            call.respond(HttpStatusCode.OK, conversation)
        }

        // ── Messages ────────────────────────────────────────────────────────

        /** Get messages in a conversation (paginated, newest-first). */
        get("/api/conversations/{id}/messages") {
            val phone = call.phone()
            val conversationId = call.parameters["id"]
                ?: return@get call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Missing conversation ID"))

            if (!isParticipant(conversationId, phone)) {
                return@get call.respond(HttpStatusCode.Forbidden, mapOf("error" to "Not a participant"))
            }

            val beforeId = call.request.queryParameters["before"]
            val limit = (call.request.queryParameters["limit"]?.toIntOrNull() ?: 30).coerceIn(1, 100)

            val messages = MessageStore.getMessages(conversationId, beforeId = beforeId, limit = limit + 1)
            val hasMore = messages.size > limit
            val result = if (hasMore) messages.dropLast(1) else messages

            call.respond(HttpStatusCode.OK, MessagesResponse(messages = result, hasMore = hasMore))
        }

        /** Send a message in a conversation. */
        post("/api/conversations/{id}/messages") {
            val phone = call.phone()
            val conversationId = call.parameters["id"]
                ?: return@post call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Missing conversation ID"))

            if (!isParticipant(conversationId, phone)) {
                return@post call.respond(HttpStatusCode.Forbidden, mapOf("error" to "Not a participant"))
            }

            val body = runCatching { call.receive<SendMessageRequest>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid request body"))

            if (body.text.isNullOrBlank() && body.attachments.isEmpty()) {
                return@post call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Message must have text or attachments"))
            }

            val message = MessageStore.sendMessage(
                conversationId = conversationId,
                senderPhone = phone,
                text = body.text,
                attachments = body.attachments,
                replyToId = body.replyToId,
            )

            ConversationStore.updateTimestamp(conversationId)

            // Broadcast to other participants via WebSocket
            val otherPhones = ConversationStore.getParticipantPhones(conversationId).filter { it != phone }
            for (otherPhone in otherPhones) {
                // Send the message frame
                WebSocketManager.sendToUser(
                    otherPhone,
                    WsFrame(type = "new_message", message = message),
                )
                // If the user is connected, mark the message as delivered for them
                if (WebSocketManager.isConnected(otherPhone)) {
                    MessageStore.markDelivered(message.id, otherPhone)
                    // Notify the sender that it was delivered
                    WebSocketManager.sendToUser(
                        phone,
                        WsFrame(
                            type = "message_status",
                            messageId = message.id,
                            senderPhone = otherPhone,
                            status = "delivered",
                        ),
                    )
                }
            }

            call.respond(HttpStatusCode.OK, message)
        }

        /** Mark messages as read up to a specific message. */
        post("/api/conversations/{id}/read") {
            val phone = call.phone()
            val conversationId = call.parameters["id"]
                ?: return@post call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Missing conversation ID"))

            val body = runCatching { call.receive<MarkReadRequest>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid request body"))

            MessageStore.markRead(conversationId, phone, body.lastReadMessageId)

            // Notify other participants
            WebSocketManager.sendToConversation(
                conversationId = conversationId,
                frame = WsFrame(
                    type = "message_status",
                    messageId = body.lastReadMessageId,
                    senderPhone = phone,
                    status = "read",
                ),
                excludePhone = phone,
            )

            call.respond(HttpStatusCode.OK, mapOf("status" to "ok"))
        }

        // ── Users / Contacts ────────────────────────────────────────────────

        /** List all registered users. */
        get("/api/users") {
            val phone = call.phone()
            val users = org.sankar.chatnow.auth.UserStore.findAll()
                .filter { it.phoneNumber != phone }
                .map { UserProfileDto(phoneNumber = it.phoneNumber) }
            call.respond(HttpStatusCode.OK, UserListResponse(users = users))
        }

        /** Search registered users by phone number. */
        get("/api/users/search") {
            val phone = call.phone()
            val query = call.request.queryParameters["q"] ?: ""
            val users = org.sankar.chatnow.auth.UserStore.search(query)
                .filter { it.phoneNumber != phone }
                .map { UserProfileDto(phoneNumber = it.phoneNumber) }
            call.respond(HttpStatusCode.OK, UserListResponse(users = users))
        }
    }
}

// ─── WebSocket message handler ────────────────────────────────────────────────

private suspend fun handleWebSocketMessage(senderPhone: String, text: String) {
    try {
        val frame = json.decodeFromString<WsFrame>(text)
        when (frame.type) {
            "ping" -> {
                WebSocketManager.sendToUser(senderPhone, WsFrame(type = "pong"))
            }
            "typing" -> {
                frame.conversationId?.let { convId ->
                    WebSocketManager.sendToConversation(
                        conversationId = convId,
                        frame = WsFrame(type = "typing", conversationId = convId, senderPhone = senderPhone),
                        excludePhone = senderPhone,
                    )
                }
            }
            "mark_read" -> {
                val convId = frame.conversationId ?: return
                val msgId = frame.lastReadMessageId ?: return
                MessageStore.markRead(convId, senderPhone, msgId)
                WebSocketManager.sendToConversation(
                    conversationId = convId,
                    frame = WsFrame(type = "message_status", messageId = msgId, senderPhone = senderPhone, status = "read"),
                    excludePhone = senderPhone,
                )
            }
            "vote" -> {
                val attachmentId = frame.attachmentId ?: return
                val options = frame.selectedOptions ?: return
                MessageStore.votePoll(attachmentId, senderPhone, options)
                // Broadcast updated poll results to all participants
                val pollResults = MessageStore.getPollResults(attachmentId)
                // Need to find conversation for this attachment
                WebSocketManager.sendToConversation(
                    conversationId = findConversationByAttachment(attachmentId) ?: return,
                    frame = WsFrame(type = "poll_updated", attachmentId = attachmentId, selectedOptions = options, senderPhone = senderPhone),
                    excludePhone = senderPhone,
                )
            }
        }
    } catch (_: Exception) {
        WebSocketManager.sendToUser(senderPhone, WsFrame(type = "error", code = "parse_error", errorMessage = "Invalid frame"))
    }
}

// ─── Helpers ──────────────────────────────────────────────────────────────────

/**
 * Extract the authenticated phone number from the JWT principal.
 */
private fun ApplicationCall.phone(): String {
    val principal = principal<JWTPrincipal>()!!
    return principal.payload.getClaim("phone")?.asString()
        ?: error("Phone claim missing from JWT")
}

/**
 * Check if a phone number is a participant in a conversation.
 */
private fun isParticipant(conversationId: String, phone: String): Boolean {
    val participants = ConversationStore.getParticipantPhones(conversationId)
    return participants.contains(phone)
}

/**
 * Find the conversation ID that contains a given attachment.
 * This is a helper for poll vote broadcasting.
 */
private fun findConversationByAttachment(attachmentId: String): String? {
    return org.sankar.chatnow.db.DatabaseManager.withConnection { conn ->
        conn.prepareStatement(
            """SELECT m.${org.sankar.chatnow.db.Schema.Messages.CONVERSATION_ID}
               FROM ${org.sankar.chatnow.db.Schema.Attachments.TABLE} a
               JOIN ${org.sankar.chatnow.db.Schema.Messages.TABLE} m ON a.${org.sankar.chatnow.db.Schema.Attachments.MESSAGE_ID} = m.${org.sankar.chatnow.db.Schema.Messages.ID}
               WHERE a.${org.sankar.chatnow.db.Schema.Attachments.ID} = ?"""
        ).use { stmt ->
            stmt.setString(1, attachmentId)
            stmt.executeQuery().use { rs ->
                if (rs.next()) rs.getString(1) else null
            }
        }
    }
}
