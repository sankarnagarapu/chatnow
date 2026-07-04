package org.sankar.chatnow.chat

import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlinx.serialization.encodeToString
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory WebSocket session manager.
 *
 * Maintains a mapping of phone_number → set of WebSocketServerSession so the server
 * can deliver real-time frames to all connected devices for the same user.
 */
object WebSocketManager {
    private val sessions = ConcurrentHashMap<String, MutableSet<WebSocketServerSession>>()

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
        sessions.containsKey(phone) && sessions[phone]?.isNotEmpty() == true

    /**
     * Send a frame to all sessions for a specific user.
     * Stale sessions are cleaned up on send failure.
     */
    suspend fun sendToUser(phone: String, frame: WsFrame) {
        val userSessions = sessions[phone] ?: return
        val stale = mutableListOf<WebSocketServerSession>()
        val text = WireJson.encodeToString(frame)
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
     * Send a frame to all phones in [participantPhones], optionally excluding [excludePhone].
     * The caller is responsible for resolving participant phones.
     */
    suspend fun sendToConversation(participantPhones: List<String>, frame: WsFrame, excludePhone: String? = null) {
        for (phone in participantPhones) {
            if (phone == excludePhone) continue
            sendToUser(phone, frame)
        }
    }

    /** Get count of currently connected users. */
    fun connectedCount(): Int = sessions.size
}
