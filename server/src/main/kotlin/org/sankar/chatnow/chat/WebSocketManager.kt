package org.sankar.chatnow.chat

import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory WebSocket session manager.
 *
 * Maintains a mapping of phone_number → WebSocketSession so the server
 * can deliver real-time frames to connected clients.
 */
object WebSocketManager {
    private val sessions = ConcurrentHashMap<String, WebSocketServerSession>()

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    fun register(phone: String, session: WebSocketServerSession) {
        sessions[phone] = session
    }

    fun unregister(phone: String) {
        sessions.remove(phone)
    }

    fun isConnected(phone: String): Boolean = sessions.containsKey(phone)

    /**
     * Send a frame to a specific user.
     */
    suspend fun sendToUser(phone: String, frame: WsFrame) {
        val session = sessions[phone] ?: return
        try {
            val text = json.encodeToString(frame)
            session.send(Frame.Text(text))
        } catch (_: Exception) {
            sessions.remove(phone)
        }
    }

    /**
     * Send a frame to all participants in a conversation, optionally excluding the sender.
     */
    suspend fun sendToConversation(conversationId: String, frame: WsFrame, excludePhone: String? = null) {
        val participants = ConversationStore.getParticipantPhones(conversationId)
        for (phone in participants) {
            if (phone == excludePhone) continue
            sendToUser(phone, frame)
        }
    }

    /** Get count of currently connected users. */
    fun connectedCount(): Int = sessions.size
}
