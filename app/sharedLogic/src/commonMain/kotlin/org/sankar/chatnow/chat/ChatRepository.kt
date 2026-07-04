package org.sankar.chatnow.chat

import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.serialization.json.Json

/**
 * HTTP REST client for all chat API operations.
 *
 * WebSocket lifecycle is handled by [ChatWebSocketClient].
 * Follows the same pattern as [org.sankar.chatnow.auth.AuthRepository].
 */
class ChatRepository(
    private val serverUrl: String,
    private val getAccessToken: () -> String?,
    private val client: HttpClient = defaultClient(),
) {
    companion object {
        fun defaultClient(): HttpClient = HttpClient {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; encodeDefaults = true })
            }
            install(HttpTimeout) {
                requestTimeoutMillis = 30_000
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 15_000
            }
        }
    }

    // ─── Headers helper ─────────────────────────────────────────────────────

    private fun HttpRequestBuilder.auth() {
        val token = getAccessToken()
        if (token != null) header(HttpHeaders.Authorization, "Bearer $token")
    }

    // ─── Conversations ──────────────────────────────────────────────────────

    suspend fun getConversations(): List<ConversationDto> {
        return try {
            val response = client.get("$serverUrl/api/conversations") { auth() }
            if (response.status == HttpStatusCode.OK) {
                response.body<ConversationListResponse>().conversations
            } else emptyList()
        } catch (_: Exception) { emptyList() }
    }

    suspend fun createConversation(participantPhone: String, type: String = "individual", name: String? = null): ConversationDto? {
        return try {
            val response = client.post("$serverUrl/api/conversations") {
                auth()
                contentType(ContentType.Application.Json)
                setBody(CreateConversationRequest(participantPhone = participantPhone, type = type, name = name))
            }
            if (response.status == HttpStatusCode.OK) response.body<ConversationDto>() else null
        } catch (_: Exception) { null }
    }

    // ─── Messages ───────────────────────────────────────────────────────────

    suspend fun getMessages(conversationId: String, beforeId: String? = null, limit: Int = 30): MessagesResponse {
        return try {
            val response = client.get("$serverUrl/api/conversations/$conversationId/messages") {
                auth()
                parameter("limit", limit)
                beforeId?.let { parameter("before", it) }
            }
            if (response.status == HttpStatusCode.OK) response.body<MessagesResponse>()
            else MessagesResponse(messages = emptyList(), hasMore = false)
        } catch (_: Exception) { MessagesResponse(messages = emptyList(), hasMore = false) }
    }

    suspend fun sendMessage(
        conversationId: String,
        text: String?,
        attachments: List<AttachmentPayload> = emptyList(),
        replyToId: String? = null,
    ): MessageDto? {
        return try {
            val response = client.post("$serverUrl/api/conversations/$conversationId/messages") {
                auth()
                contentType(ContentType.Application.Json)
                setBody(SendMessageRequest(text = text, attachments = attachments, replyToId = replyToId))
            }
            if (response.status == HttpStatusCode.OK) response.body<MessageDto>() else null
        } catch (_: Exception) { null }
    }

    suspend fun markRead(conversationId: String, lastReadMessageId: String) {
        try {
            client.post("$serverUrl/api/conversations/$conversationId/read") {
                auth()
                contentType(ContentType.Application.Json)
                setBody(MarkReadRequest(lastReadMessageId = lastReadMessageId))
            }
        } catch (_: Exception) { /* best-effort */ }
    }

    // ─── Users / Contacts ───────────────────────────────────────────────────

    suspend fun getRegisteredUsers(): List<UserProfileDto> {
        return try {
            val response = client.get("$serverUrl/api/users") { auth() }
            if (response.status == HttpStatusCode.OK) response.body<UserListResponse>().users
            else emptyList()
        } catch (_: Exception) { emptyList() }
    }

    suspend fun searchUsers(query: String): List<UserProfileDto> {
        return try {
            val response = client.get("$serverUrl/api/users/search") {
                auth()
                parameter("q", query)
            }
            if (response.status == HttpStatusCode.OK) response.body<UserListResponse>().users
            else emptyList()
        } catch (_: Exception) { emptyList() }
    }
}
