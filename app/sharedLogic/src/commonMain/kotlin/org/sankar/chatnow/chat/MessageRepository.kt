package org.sankar.chatnow.chat

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.datetime.Clock
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.json.Json
import org.sankar.chatnow.db.MessageStore

sealed interface MessageEffect {
    data class SendFailed(val localId: String, val error: String) : MessageEffect
    data class SendSucceeded(val localId: String, val serverId: String) : MessageEffect
}

/**
 * Coordinates local persistence (MessageStore) with server API (ChatRepository).
 *
 * Save-then-send pattern:
 * 1. Save message locally with NOT_SENT status + add to SendQueue
 * 2. UI shows message immediately
 * 3. Send message asynchronously via ChatRepository
 * 4. On success: link serverId, update status to SENT, remove from SendQueue
 * 5. On failure: update error, schedule retry
 */
class MessageRepository(
    private val store: MessageStore,
    private val api: ChatRepository,
    private val currentUserPhone: () -> String?,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
) {
    private val _effects = MutableSharedFlow<MessageEffect>(extraBufferCapacity = 16)
    val effects: SharedFlow<MessageEffect> = _effects.asSharedFlow()

    // Retry backoff schedule in seconds
    private val retryDelays = listOf(30L, 120L, 300L, 900L, 3600L, 7200L)

    /** Observe messages for a conversation from local DB, oldest-first. */
    fun observeMessages(conversationId: String): Flow<List<LocalMessage>> =
        store.observeMessages(conversationId)

    // ─── Send (save-then-send) ──────────────────────────────────────────────

    /**
     * Save message locally and enqueue it for sending.
     * Returns the [LocalMessage] immediately so the UI can display it.
     */
    suspend fun sendMessage(
        conversationId: String,
        text: String?,
        attachments: List<AttachmentPayload> = emptyList(),
    ): LocalMessage {
        val now = Clock.System.now()
        val localMsg = LocalMessage(
            localId = generateLocalId(),
            conversationId = conversationId,
            senderPhone = currentUserPhone() ?: "unknown",
            text = text,
            status = DeliveryStatus.NOT_SENT,
            createdAt = now.toString(),
            createdAtEpoch = now.toEpochMilliseconds(),
        )

        store.saveMessage(localMsg)
        store.enqueueSend(localMsg.localId)

        // Attempt send asynchronously
        scope.launch { sendMessageAsync(localMsg) }

        return localMsg
    }

    private suspend fun sendMessageAsync(local: LocalMessage) {
        try {
            val serverMsg = api.sendMessage(
                conversationId = local.conversationId,
                text = local.text,
            )
            if (serverMsg != null) {
                store.linkServerId(local.localId, serverMsg.id)
                store.dequeueSend(local.localId)
                _effects.tryEmit(MessageEffect.SendSucceeded(local.localId, serverMsg.id))
            } else {
                throw Exception("Server returned null message")
            }
        } catch (e: Exception) {
            val msg = e.message ?: "Unknown error"
            store.updateSendError(local.localId, msg)
            store.updateSendQueueRetry(local.localId, msg, computeNextRetry(0))
            _effects.tryEmit(MessageEffect.SendFailed(local.localId, msg))
        }
    }

    // ─── Retry ──────────────────────────────────────────────────────────────

    /** Retry a previously failed message. */
    suspend fun retrySend(localId: String) {
        val msg = store.getMessageByLocalId(localId) ?: return
        store.enqueueSend(localId)
        store.updateSendError(localId, null) // clear error, set back to NOT_SENT
        scope.launch { sendMessageAsync(msg.copy(status = DeliveryStatus.NOT_SENT)) }
    }

    // ─── Status Updates (from WS) ───────────────────────────────────────────

    /** Handle a status update received via WebSocket. */
    suspend fun handleStatusUpdate(serverId: String, status: String) {
        store.updateStatusByServerId(serverId, status)
    }

    // ─── Pagination ─────────────────────────────────────────────────────────

    /** Load older messages from server and save to local DB. */
    suspend fun loadMessages(conversationId: String) {
        val response = api.getMessages(conversationId)
        store.saveMessages(response.messages.map { it.toLocalMessage() })
    }

    /** Load more messages (pagination). */
    suspend fun loadMoreMessages(conversationId: String) {
        val latest = store.getLatestMessage(conversationId)
        val beforeEpoch = latest?.createdAtEpoch?.minus(1) ?: Clock.System.now().toEpochMilliseconds()
        val response = api.getMessages(conversationId, beforeId = latest?.serverId)
        if (response.messages.isNotEmpty()) {
            store.saveMessages(response.messages.map { it.toLocalMessage() })
        }
    }

    // ─── Flush Pending Sends (on reconnect) ─────────────────────────────────

    /** Retry all pending messages in the send queue. */
    suspend fun flushPendingSends() {
        val pending = store.getPendingSends()
        for (msg in pending) {
            scope.launch { sendMessageAsync(msg) }
        }
    }

    /** Save a message received from WS (from another user). */
    suspend fun receiveMessage(messageDto: MessageDto) {
        store.saveMessage(messageDto.toLocalMessage())
    }

    // ─── Helpers ────────────────────────────────────────────────────────────

    private fun computeNextRetry(retryCount: Int): String? {
        if (retryCount >= retryDelays.size) return null // give up after max retries
        return (Clock.System.now() + retryDelays[retryCount].seconds).toString()
    }
}
