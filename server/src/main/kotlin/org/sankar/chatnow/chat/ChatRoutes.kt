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
import org.sankar.chatnow.auth.JwtService

fun Route.chatRoutes(jwtService: JwtService, chatService: ChatService = ChatService()) {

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

        chatService.registerWsSession(phone, this)
        try {
            for (frame in incoming) {
                if (frame is Frame.Text) {
                    chatService.handleWsFrame(phone, frame.readText())
                }
            }
        } catch (_: Exception) { }
        finally {
            chatService.unregisterWsSession(phone, this)
        }
    }

    // ─── All REST endpoints below require JWT auth ─────────────────────────
    authenticate("jwt-auth") {

        // ── Conversations ───────────────────────────────────────────────────

        get("/api/conversations") {
            val conversations = chatService.getConversations(call.phone())
            call.respond(HttpStatusCode.OK, ConversationListResponse(conversations))
        }

        post("/api/conversations") {
            val phone = call.phone()
            val body = runCatching { call.receive<CreateConversationRequest>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid request body"))

            val conversation = chatService.createConversation(phone, body.participantPhone, body.type, body.name)
            if (conversation == null) {
                return@post call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Cannot create conversation with yourself"))
            }

            call.respond(HttpStatusCode.OK, conversation)
        }

        get("/api/conversations/{id}") {
            val phone = call.phone()
            val conversationId = call.parameters["id"] ?: return@get call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Missing conversation ID"))
            val conversation = chatService.getConversation(conversationId)
                ?: return@get call.respond(HttpStatusCode.NotFound, mapOf("error" to "Conversation not found"))

            if (!chatService.isParticipant(conversationId, phone)) {
                return@get call.respond(HttpStatusCode.Forbidden, mapOf("error" to "Not a participant"))
            }

            call.respond(HttpStatusCode.OK, conversation)
        }

        // ── Messages ────────────────────────────────────────────────────────

        get("/api/conversations/{id}/messages") {
            val phone = call.phone()
            val conversationId = call.parameters["id"]
                ?: return@get call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Missing conversation ID"))

            if (!chatService.isParticipant(conversationId, phone)) {
                return@get call.respond(HttpStatusCode.Forbidden, mapOf("error" to "Not a participant"))
            }

            val beforeId = call.request.queryParameters["before"]
            val limit = (call.request.queryParameters["limit"]?.toIntOrNull() ?: 30).coerceIn(1, 100)

            val response = chatService.getMessages(conversationId, beforeId, limit)
            call.respond(HttpStatusCode.OK, response)
        }

        post("/api/conversations/{id}/messages") {
            val phone = call.phone()
            val conversationId = call.parameters["id"]
                ?: return@post call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Missing conversation ID"))

            if (!chatService.isParticipant(conversationId, phone)) {
                return@post call.respond(HttpStatusCode.Forbidden, mapOf("error" to "Not a participant"))
            }

            val body = runCatching { call.receive<SendMessageRequest>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid request body"))

            val message = chatService.sendMessage(
                conversationId = conversationId,
                senderPhone = phone,
                text = body.text,
                attachments = body.attachments,
                replyToId = body.replyToId,
            )
            if (message == null) {
                return@post call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Message must have text or attachments"))
            }

            call.respond(HttpStatusCode.OK, message)
        }

        post("/api/conversations/{id}/read") {
            val phone = call.phone()
            val conversationId = call.parameters["id"]
                ?: return@post call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Missing conversation ID"))

            val body = runCatching { call.receive<MarkReadRequest>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid request body"))

            chatService.markRead(conversationId, phone, body.lastReadMessageId)

            // Notify other participants via WebSocket
            val participants = chatService.getConversationParticipants(conversationId)
            WebSocketManager.sendToConversation(
                participantPhones = participants,
                frame = WsFrame(type = "message_status", messageId = body.lastReadMessageId, senderPhone = phone, status = "read"),
                excludePhone = phone,
            )

            call.respond(HttpStatusCode.OK, mapOf("status" to "ok"))
        }

        // ── Users / Contacts ────────────────────────────────────────────────

        get("/api/users") {
            val phone = call.phone()
            val users = chatService.getUsers(excludePhone = phone)
            call.respond(HttpStatusCode.OK, UserListResponse(users = users))
        }

        get("/api/users/search") {
            val phone = call.phone()
            val query = call.request.queryParameters["q"] ?: ""
            val users = chatService.searchUsers(query, excludePhone = phone)
            call.respond(HttpStatusCode.OK, UserListResponse(users = users))
        }
    }
}

/**
 * Extract the authenticated phone number from the JWT principal.
 */
internal fun ApplicationCall.phone(): String {
    val principal = principal<JWTPrincipal>()!!
    return principal.payload.getClaim("phone")?.asString()
        ?: error("Phone claim missing from JWT")
}
