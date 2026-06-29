package org.sankar.chatnow.chat

import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.plugins.websocket.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.websocket.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.Json

/**
 * HTTP + WebSocket client for all chat operations.
 *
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
            install(WebSockets)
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

    // ─── WebSocket ──────────────────────────────────────────────────────────

    @Volatile
    private var webSocketSession: WebSocketSession? = null
    private var wsJob: Job? = null

    private val _incomingFrames = MutableSharedFlow<WsFrame>(extraBufferCapacity = 64)
    val incomingFrames: SharedFlow<WsFrame> = _incomingFrames.asSharedFlow()

    /**
     * Start a WebSocket connection in the given coroutine scope.
     * The connection auto-reconnects on failure.
     */
    fun connectWebSocket(scope: CoroutineScope) {
        wsJob?.cancel()
        wsJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                try {
                    val token = getAccessToken() ?: break
                    client.webSocket("$serverUrl/ws/chat?token=$token") {
                        webSocketSession = this

                        // Launch a heartbeat coroutine that sends ping every 30s
                        val heartbeatJob = launch {
                            while (isActive) {
                                delay(30_000)
                                try {
                                    val pingFrame = Json.encodeToString(WsFrame.serializer(), WsFrame(type = "ping"))
                                    send(Frame.Text(pingFrame))
                                } catch (_: Exception) { break }
                            }
                        }

                        try {
                            for (frame in incoming) {
                                if (frame is Frame.Text) {
                                    val text = frame.readText()
                                    try {
                                        val wsFrame = Json.decodeFromString<WsFrame>(text)
                                        // Use tryEmit instead of emit to avoid blocking frame processing
                                        _incomingFrames.tryEmit(wsFrame)
                                    } catch (_: Exception) { }
                                }
                            }
                        } finally {
                            heartbeatJob.cancel()
                            webSocketSession = null
                        }
                    }
                } catch (_: CancellationException) {
                    break
                } catch (_: Exception) {
                    // Connection failed, wait before retry
                    webSocketSession = null
                    delay(3000)
                }
            }
        }
    }

    fun disconnectWebSocket() {
        wsJob?.cancel()
        wsJob = null
        webSocketSession = null
    }

    suspend fun sendWsFrame(frame: WsFrame) {
        try {
            val session = webSocketSession
            if (session != null) {
                val text = Json.encodeToString(org.sankar.chatnow.chat.WsFrame.serializer(), frame)
                session.send(Frame.Text(text))
            }
        } catch (_: Exception) { }
    }

    suspend fun sendTyping(conversationId: String) {
        sendWsFrame(WsFrame(type = "typing", conversationId = conversationId))
    }

    fun isWebSocketConnected(): Boolean = webSocketSession != null && webSocketSession?.isActive == true
}
