package org.sankar.chatnow.chat

import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory WebSocket session manager.
 *
 * Maintains a mapping of phone_number → set of WebSocketServerSession so the server
 * can deliver real-time frames to all connected devices for the same user.
 */
object WebSocketManager {
    private val sessions = ConcurrentHashMap<String, MutableSet<WebSocketServerSession>>()

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    fun register(phone: String, session: WebSocketServerSession) {
        sessions.computeIfAbsent(phone) { ConcurrentHashMap.newKeySet() }.add(session)
    }

    fun unregister(phone: String, session: WebSocketServerSession) {
        sessions.computeIfPresent(phone) { _, set ->
            set.remove(session)
            if (set.isEmpty()) null else set
        }
    }

    fun isConnected(phone: String): Boolean =
        sessions[phone]?.any { it.isActive } == true

    /**
     * Send a frame to all sessions for a specific user.
     * Stale sessions are cleaned up on send failure.
     */
    suspend fun sendToUser(phone: String, frame: WsFrame) {
        val userSessions = sessions[phone] ?: return
        val stale = mutableListOf<WebSocketServerSession>()
        val text = json.encodeToString(frame)
        for (session in userSessions) {
            try {
                session.send(Frame.Text(text))
            } catch (_: Exception) {
                stale.add(session)
            }
        }
        if (stale.isNotEmpty()) {
            sessions.computeIfPresent(phone) { _, set ->
                set.removeAll(stale)
                if (set.isEmpty()) null else set
            }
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
