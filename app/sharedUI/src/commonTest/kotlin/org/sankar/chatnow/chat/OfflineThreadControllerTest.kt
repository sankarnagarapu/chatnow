package org.sankar.chatnow.chat

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import org.sankar.chatnow.db.OfflineMessageStore

class OfflineThreadControllerTest {
    @Test
    fun pendingSendUpdatesObservedThreadWithoutNetworkEvent() = runTest {
        val store = FakeOfflineMessageStore()
        val repository = MessageRepository(
            offlineStore = store,
            currentUserId = { "user-1" },
            idGenerator = { "client-1" },
            nowMillis = { 100 },
        )
        val controller = OfflineThreadController(repository)

        controller.sendMessage("conversation-1", "hello")

        assertEquals(
            listOf(
                OfflineMessage(
                    id = "client-1",
                    conversationId = "conversation-1",
                    senderId = "user-1",
                    body = "hello",
                    createdAt = 100,
                    serverSeq = null,
                    status = OfflineMessageStatus.PENDING,
                )
            ),
            controller.observeMessages("conversation-1").first(),
        )
    }

    @Test
    fun retryFailedMessageReusesClientMessageId() = runTest {
        val store = FakeOfflineMessageStore()
        val repository = MessageRepository(
            offlineStore = store,
            currentUserId = { "user-1" },
            idGenerator = { "new-id-should-not-be-used" },
            nowMillis = { 200 },
        )
        val controller = OfflineThreadController(repository)
        store.upsertServerMessage(
            OfflineMessage(
                id = "client-1",
                conversationId = "conversation-1",
                senderId = "user-1",
                body = "retry me",
                createdAt = 100,
                serverSeq = null,
                status = OfflineMessageStatus.FAILED,
            )
        )

        controller.retryMessage("client-1")

        val messages = controller.observeMessages("conversation-1").first()
        assertEquals(1, messages.size)
        assertEquals("client-1", messages.single().id)
        assertEquals(OfflineMessageStatus.PENDING, messages.single().status)
    }
}

private class FakeOfflineMessageStore : OfflineMessageStore {
    private val messages = linkedMapOf<String, OfflineMessage>()
    private val cursors = mutableMapOf<String, Long>()
    private val version = MutableStateFlow(0)

    override fun observeMessages(conversationId: String) =
        version.map {
            messages.values
                .filter { it.conversationId == conversationId }
                .sortedWith(
                    compareBy<OfflineMessage> { it.serverSeq ?: Long.MAX_VALUE }
                        .thenBy { it.createdAt }
                )
        }

    override fun observeAllMessages() =
        version.map {
            messages.values
                .sortedWith(
                    compareBy<OfflineMessage> { it.conversationId }
                        .thenBy { it.serverSeq ?: Long.MAX_VALUE }
                        .thenBy { it.createdAt }
                )
        }

    override fun observePendingMessages() =
        version.map {
            messages.values
                .filter { it.status == OfflineMessageStatus.PENDING }
                .sortedBy { it.createdAt }
        }

    override suspend fun insertPending(message: OfflineMessage) {
        messages[message.id] = message.copy(status = OfflineMessageStatus.PENDING, serverSeq = null)
        bump()
    }

    override suspend fun getPendingMessages(): List<OfflineMessage> =
        messages.values.filter { it.status == OfflineMessageStatus.PENDING }

    override suspend fun markStatus(id: String, status: OfflineMessageStatus) {
        messages[id]?.let { messages[id] = it.copy(status = status) }
        bump()
    }

    override suspend fun markAcked(clientMessageId: String, serverSeq: Long) {
        messages[clientMessageId]?.let {
            messages[clientMessageId] = it.copy(serverSeq = serverSeq, status = OfflineMessageStatus.DELIVERED)
        }
        bump()
    }

    override suspend fun markRejected(clientMessageId: String) {
        messages[clientMessageId]?.let {
            messages[clientMessageId] = it.copy(status = OfflineMessageStatus.FAILED)
        }
        bump()
    }

    override suspend fun upsertServerMessage(message: OfflineMessage) {
        messages[message.id] = message
        bump()
    }

    override suspend fun getSyncStates(): List<SyncState> =
        cursors.map { (conversationId, lastSeq) -> SyncState(conversationId, lastSeq) }

    override suspend fun getKnownConversationIds(): List<String> =
        (messages.values.map { it.conversationId } + cursors.keys).distinct()

    override suspend fun getLastSeq(conversationId: String): Long =
        cursors[conversationId] ?: 0L

    override suspend fun advanceCursor(conversationId: String, serverSeq: Long) {
        val current = cursors[conversationId] ?: 0L
        if (serverSeq > current) {
            cursors[conversationId] = serverSeq
        }
        bump()
    }

    private fun bump() {
        version.value += 1
    }
}
