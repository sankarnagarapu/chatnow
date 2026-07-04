package org.sankar.chatnow.chat

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.Clock
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.json.Json
import org.sankar.chatnow.db.OfflineMessageStore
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
    private val api: ChatRepository?,
    private val currentUserPhone: () -> String?,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
) {
    constructor(
        offlineStore: OfflineMessageStore,
        currentUserId: () -> String?,
        idGenerator: () -> String = ::generateUlid,
        nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    ) : this(
        store = LegacyUnavailableMessageStore,
        api = null,
        currentUserPhone = currentUserId,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    ) {
        this.offlineStore = offlineStore
        this.idGenerator = idGenerator
        this.nowMillis = nowMillis
    }

    private var offlineStore: OfflineMessageStore? = null
    private var idGenerator: () -> String = ::generateUlid
    private var nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() }

    private val _effects = MutableSharedFlow<MessageEffect>(extraBufferCapacity = 16)
    val effects: SharedFlow<MessageEffect> = _effects.asSharedFlow()

    // Retry backoff schedule in seconds
    private val retryDelays = listOf(30L, 120L, 300L, 900L, 3600L, 7200L)

    private val stateInScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * Aggregated offline messages across every conversation, exposed as a hot [StateFlow]
     * so SKIE can bridge it to a typed Swift `AsyncSequence`. Order matches the per-thread
     * sort (PENDING last via server_seq COALESCE). Use this from non-Compose surfaces that
     * can't subscribe to a cold [Flow] per conversation; Android/Desktop keep using
     * [observeOfflineMessages] for per-thread observation.
     *
     * Backed by [offlineStore] which is only present on the offline constructor; accessing
     * this on a legacy-constructed [MessageRepository] throws [IllegalStateException].
     *
     * Sharing is [SharingStarted.Lazily] with the [Dispatchers.Default] scope so the underlying
     * collector only spins up on first subscription and isn't tied to the [Main] dispatcher
     * (which is unavailable in unit tests and unused for a DB read).
     *
     * The delegate is lazy so it doesn't run during primary-constructor initialization —
     * [offlineStore] is assigned in the secondary constructor body, after `this(...)` returns.
     */
    val offlineMessages: StateFlow<List<OfflineMessage>> by lazy {
        requireOfflineStore()
            .observeAllMessages()
            .stateIn(stateInScope, SharingStarted.Lazily, emptyList())
    }

    /** Observe messages for a conversation from local DB, oldest-first. */
    fun observeMessages(conversationId: String): Flow<List<LocalMessage>> =
        store.observeMessages(conversationId)

    fun observeOfflineMessages(conversationId: String): Flow<List<OfflineMessage>> =
        requireOfflineStore().observeMessages(conversationId)

    suspend fun sendMessage(conversationId: String, body: String): OfflineMessage {
        val message = OfflineMessage(
            id = idGenerator(),
            conversationId = conversationId,
            senderId = currentUserPhone() ?: "unknown",
            body = body,
            createdAt = nowMillis(),
            serverSeq = null,
            status = OfflineMessageStatus.PENDING,
        )
        requireOfflineStore().insertPending(message)
        return message
    }

    suspend fun retryOfflineMessage(clientMessageId: String) {
        requireOfflineStore().markStatus(clientMessageId, OfflineMessageStatus.PENDING)
    }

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
            val serverMsg = requireNotNull(api) {
                "This MessageRepository was not constructed for legacy REST sending"
            }.sendMessage(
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
        val response = requireNotNull(api) {
            "This MessageRepository was not constructed for legacy REST loading"
        }.getMessages(conversationId)
        store.saveMessages(response.messages.map { it.toLocalMessage() })
    }

    /** Load more messages (pagination). */
    suspend fun loadMoreMessages(conversationId: String) {
        val latest = store.getLatestMessage(conversationId)
        val beforeEpoch = latest?.createdAtEpoch?.minus(1) ?: Clock.System.now().toEpochMilliseconds()
        val response = requireNotNull(api) {
            "This MessageRepository was not constructed for legacy REST loading"
        }.getMessages(conversationId, beforeId = latest?.serverId)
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

    private fun requireOfflineStore(): OfflineMessageStore =
        requireNotNull(offlineStore) {
            "This MessageRepository was not constructed for offline-first sync"
        }
}

private object LegacyUnavailableMessageStore : MessageStore {
    override fun observeMessages(conversationId: String): Flow<List<LocalMessage>> = error("Legacy store unavailable")
    override suspend fun saveMessage(message: LocalMessage) = error("Legacy store unavailable")
    override suspend fun saveMessages(messages: List<LocalMessage>) = error("Legacy store unavailable")
    override suspend fun updateStatusByLocalId(localId: String, status: String) = error("Legacy store unavailable")
    override suspend fun updateStatusByServerId(serverId: String, status: String) = error("Legacy store unavailable")
    override suspend fun linkServerId(localId: String, serverId: String) = error("Legacy store unavailable")
    override suspend fun updateSendError(localId: String, error: String?) = error("Legacy store unavailable")
    override suspend fun updateSendQueueRetry(localId: String, error: String?, nextRetryAt: String?) = error("Legacy store unavailable")
    override suspend fun getPendingSends(): List<LocalMessage> = error("Legacy store unavailable")
    override suspend fun enqueueSend(localId: String) = error("Legacy store unavailable")
    override suspend fun dequeueSend(localId: String) = error("Legacy store unavailable")
    override suspend fun getMessagesBefore(conversationId: String, beforeEpoch: Long, limit: Int): List<LocalMessage> = error("Legacy store unavailable")
    override suspend fun getLatestMessage(conversationId: String): LocalMessage? = error("Legacy store unavailable")
    override suspend fun getConversationIds(): List<String> = error("Legacy store unavailable")
    override suspend fun getMessageByLocalId(localId: String): LocalMessage? = error("Legacy store unavailable")
    override suspend fun getMessageByServerId(serverId: String): LocalMessage? = error("Legacy store unavailable")
}
