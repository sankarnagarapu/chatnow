package org.sankar.chatnow.chat

import io.ktor.client.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.plugins.websocket.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.websocket.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

interface SyncWebSocketClient {
    val incomingServerFrames: SharedFlow<String>
    suspend fun connectOnce(onConnected: suspend () -> Unit): Boolean
    suspend fun sendClientFrame(frame: ClientToServer): Boolean
    fun disconnect()
}

/**
 * Dedicated WebSocket client for real-time chat features.
 *
 * Split out from [ChatRepository] so WebSocket lifecycle management
 * (connect, reconnect, heartbeat, frame reading) is separate from REST API calls.
 */
class ChatWebSocketClient(
    private val serverUrl: String,
    private val getAccessToken: () -> String?,
    private val client: HttpClient = defaultWsClient(),
) : SyncWebSocketClient {
    constructor(
        serverUrl: String,
        getAccessToken: () -> String?,
    ) : this(
        serverUrl = serverUrl,
        getAccessToken = getAccessToken,
        client = defaultWsClient(),
    )

    companion object {
        fun defaultWsClient(): HttpClient = HttpClient {
            install(ContentNegotiation) {
                json(WireJson)
            }
            install(WebSockets)
            install(HttpTimeout) {
                requestTimeoutMillis = 30_000
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 15_000
            }
        }
    }

    @kotlin.concurrent.Volatile
    private var webSocketSession: WebSocketSession? = null
    private var wsJob: Job? = null

    private val _incomingFrames = MutableSharedFlow<WsFrame>(extraBufferCapacity = 64)
    val incomingFrames: SharedFlow<WsFrame> = _incomingFrames.asSharedFlow()

    private val _incomingServerFrames = MutableSharedFlow<String>(extraBufferCapacity = 64)
    override val incomingServerFrames: SharedFlow<String> = _incomingServerFrames.asSharedFlow()

    /**
     * Start a WebSocket connection in the given coroutine scope.
     * The connection auto-reconnects on failure.
     */
    fun connect(scope: CoroutineScope) {
        wsJob?.cancel()
        wsJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                connectOnce {}
                delay(3000)
            }
        }
    }

    override fun disconnect() {
        wsJob?.cancel()
        wsJob = null
        webSocketSession = null
    }

    override suspend fun connectOnce(onConnected: suspend () -> Unit): Boolean {
        val token = getAccessToken() ?: return false
        return try {
            client.webSocket("$serverUrl/ws/chat?token=$token") {
                webSocketSession = this
                onConnected()

                val heartbeatJob = launch {
                    while (isActive) {
                        delay(30_000)
                        try {
                            val pingFrame = WireJson.encodeToString(WsFrame.serializer(), WsFrame(type = "ping"))
                            send(Frame.Text(pingFrame))
                        } catch (_: Exception) {
                            break
                        }
                    }
                }

                try {
                    for (frame in incoming) {
                        if (frame is Frame.Text) {
                            val text = frame.readText()
                            _incomingServerFrames.tryEmit(text)
                            try {
                                val wsFrame = WireJson.decodeFromString<WsFrame>(text)
                                _incomingFrames.tryEmit(wsFrame)
                            } catch (_: Exception) {
                            }
                        }
                    }
                } finally {
                    heartbeatJob.cancel()
                    webSocketSession = null
                }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            webSocketSession = null
            false
        }
    }

    suspend fun sendFrame(frame: WsFrame) {
        try {
            val session = webSocketSession
            if (session != null) {
                val text = WireJson.encodeToString(WsFrame.serializer(), frame)
                session.send(Frame.Text(text))
            }
        } catch (_: Exception) { }
    }

    override suspend fun sendClientFrame(frame: ClientToServer): Boolean =
        sendRaw(frame.encode())

    private suspend fun sendRaw(text: String): Boolean {
        return try {
            val session = webSocketSession ?: return false
            session.send(Frame.Text(text))
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun sendTyping(conversationId: String) {
        sendFrame(WsFrame(type = "typing", conversationId = conversationId))
    }

    fun isConnected(): Boolean = webSocketSession != null && webSocketSession?.isActive == true
}
