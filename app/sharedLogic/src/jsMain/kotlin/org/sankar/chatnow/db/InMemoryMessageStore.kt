package org.sankar.chatnow.db

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.sankar.chatnow.chat.DeliveryStatus
import org.sankar.chatnow.chat.LocalMessage

/**
 * JS in-memory message store.
 * No SQLDelight — all data lives in a HashMap.
 */
internal class InMemoryMessageStore : MessageStore {
    private val messages = mutableMapOf<String, MutableList<LocalMessage>>()
    private val sendQueue = mutableListOf<String>()
    private val flow = MutableStateFlow(Unit)

    override fun observeMessages(conversationId: String): Flow<List<LocalMessage>> {
        return flow.map {
            messages[conversationId]?.sortedByDescending { it.createdAtEpoch }?.reversed() ?: emptyList()
        }
    }

    override suspend fun saveMessage(message: LocalMessage) {
        val list = messages.getOrPut(message.conversationId) { mutableListOf() }
        val idx = list.indexOfFirst { it.localId == message.localId }
        if (idx >= 0) list[idx] = message else list.add(message)
        flow.value = Unit
    }

    override suspend fun saveMessages(messagesList: List<LocalMessage>) {
        for (msg in messagesList) saveMessage(msg)
    }

    override suspend fun updateStatusByLocalId(localId: String, status: String) {
        for (entry in messages) {
            val idx = entry.value.indexOfFirst { it.localId == localId }
            if (idx >= 0) {
                entry.value[idx] = entry.value[idx].copy(
                    status = DeliveryStatus.fromServerString(status)
                )
                flow.value = Unit
                return
            }
        }
    }

    override suspend fun updateStatusByServerId(serverId: String, status: String) {
        for (entry in messages) {
            val idx = entry.value.indexOfFirst { it.serverId == serverId }
            if (idx >= 0) {
                entry.value[idx] = entry.value[idx].copy(
                    status = DeliveryStatus.fromServerString(status)
                )
                flow.value = Unit
                return
            }
        }
    }

    override suspend fun linkServerId(localId: String, serverId: String) {
        for (entry in messages) {
            val idx = entry.value.indexOfFirst { it.localId == localId }
            if (idx >= 0) {
                entry.value[idx] = entry.value[idx].copy(
                    serverId = serverId,
                    status = DeliveryStatus.SENT,
                )
                flow.value = Unit
                return
            }
        }
    }

    override suspend fun updateSendError(localId: String, error: String?) {
        for (entry in messages) {
            val idx = entry.value.indexOfFirst { it.localId == localId }
            if (idx >= 0) {
                entry.value[idx] = entry.value[idx].copy(
                    status = DeliveryStatus.NOT_SENT,
                    sendError = error,
                )
                flow.value = Unit
                return
            }
        }
    }

    override suspend fun updateSendQueueRetry(localId: String, error: String?, nextRetryAt: String?) {
        // already handled by error update
    }

    override suspend fun getPendingSends(): List<LocalMessage> {
        return sendQueue.mapNotNull { localId ->
            messages.values.flatten().find { it.localId == localId }
        }
    }

    override suspend fun enqueueSend(localId: String) {
        if (!sendQueue.contains(localId)) sendQueue.add(localId)
    }

    override suspend fun dequeueSend(localId: String) {
        sendQueue.remove(localId)
    }

    override suspend fun getMessagesBefore(conversationId: String, beforeEpoch: Long, limit: Int): List<LocalMessage> {
        return messages[conversationId]
            ?.filter { it.createdAtEpoch < beforeEpoch }
            ?.sortedByDescending { it.createdAtEpoch }
            ?.take(limit)
            ?: emptyList()
    }

    override suspend fun getLatestMessage(conversationId: String): LocalMessage? {
        return messages[conversationId]?.maxByOrNull { it.createdAtEpoch }
    }

    override suspend fun getConversationIds(): List<String> {
        return messages.keys.toList()
    }

    override suspend fun getMessageByLocalId(localId: String): LocalMessage? {
        return messages.values.flatten().find { it.localId == localId }
    }

    override suspend fun getMessageByServerId(serverId: String): LocalMessage? {
        return messages.values.flatten().find { it.serverId == serverId }
    }
}

actual fun createMessageStore(): MessageStore = InMemoryMessageStore()

actual fun createOfflineMessageStore(): OfflineMessageStore {
    error(
        "Offline sync on web requires SQLDelight's web-worker-driver and an async worker/database init step. " +
            "The current web app does not initialize the Kotlin/JS database yet."
    )
}
