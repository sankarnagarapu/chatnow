package org.sankar.chatnow.chat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.sankar.chatnow.db.OfflineMessageStore

@OptIn(ExperimentalCoroutinesApi::class)
class OfflineSyncTest {
    @Test
    fun sendMessageWritesPendingRowWithoutNetwork() = runTest {
        val store = FakeOfflineMessageStore()
        val socket = FakeSyncSocket()
        val repository = MessageRepository(
            offlineStore = store,
            currentUserId = { "user-1" },
            idGenerator = { "client-1" },
            nowMillis = { 100 },
        )

        val message = repository.sendMessage("conversation-1", "hello")

        assertEquals("client-1", message.id)
        assertEquals(OfflineMessageStatus.PENDING, message.status)
        assertEquals(listOf(message), repository.observeOfflineMessages("conversation-1").first())
        assertTrue(socket.sentFrames.isEmpty())
    }

    @Test
    fun ackUpdatesCorrectRowByClientMessageId() = runTest {
        val store = FakeOfflineMessageStore()
        val engine = SyncEngine(store, FakeSyncSocket())
        store.insertPending(pendingMessage(id = "client-1", createdAt = 100))
        store.insertPending(pendingMessage(id = "client-2", createdAt = 101))

        engine.handleFrame(
            ServerToClient.Ack(
                clientMessageId = "client-1",
                conversationId = "conversation-1",
                serverSeq = 7,
                serverTs = 200,
            )
        )

        assertEquals(OfflineMessageStatus.DELIVERED, store.message("client-1")?.status)
        assertEquals(7, store.message("client-1")?.serverSeq)
        assertEquals(OfflineMessageStatus.PENDING, store.message("client-2")?.status)
        assertEquals(null, store.message("client-2")?.serverSeq)
    }

    @Test
    fun newMessageWithExistingIdDedupes() = runTest {
        val store = FakeOfflineMessageStore()
        val engine = SyncEngine(store, FakeSyncSocket())
        store.insertPending(pendingMessage(id = "client-1", createdAt = 100))

        engine.handleFrame(
            ServerToClient.NewMessage(
                id = "client-1",
                conversationId = "conversation-1",
                senderId = "user-1",
                body = "hello from server",
                serverSeq = 8,
                serverTs = 200,
            )
        )

        val messages = store.observeMessages("conversation-1").first()
        assertEquals(1, messages.size)
        assertEquals("hello from server", messages.single().body)
        assertEquals(OfflineMessageStatus.DELIVERED, messages.single().status)
        assertEquals(8, messages.single().serverSeq)
    }

    @Test
    fun rejectFlipsPendingMessageToFailedWithoutRetrying() = runTest {
        val store = FakeOfflineMessageStore()
        val socket = FakeSyncSocket()
        val engine = SyncEngine(store, socket)
        store.insertPending(pendingMessage(id = "client-1", createdAt = 100))

        engine.handleFrame(
            ServerToClient.Reject(
                clientMessageId = "client-1",
                reason = "new_server_reason",
            )
        )

        assertEquals(OfflineMessageStatus.FAILED, store.message("client-1")?.status)
        assertTrue(socket.sentFrames.isEmpty())
    }

    @Test
    fun unknownFrameTypeIsDroppedWithoutCrashing() = runTest {
        val store = FakeOfflineMessageStore()
        val engine = SyncEngine(store, FakeSyncSocket())

        engine.handleRawFrame("""{"type":"typing_indicator","conversationId":"conversation-1"}""")

        val event = engine.events.first()
        assertTrue(event is SyncEvent.UnknownFrameDropped)
    }

    @Test
    fun syncStateOnlyAdvancesForward() = runTest {
        val store = FakeOfflineMessageStore()
        val engine = SyncEngine(store, FakeSyncSocket())

        engine.handleFrame(
            ServerToClient.NewMessage(
                id = "server-1",
                conversationId = "conversation-1",
                senderId = "user-2",
                body = "newer",
                serverSeq = 10,
                serverTs = 200,
            )
        )
        engine.handleFrame(
            ServerToClient.NewMessage(
                id = "server-2",
                conversationId = "conversation-1",
                senderId = "user-2",
                body = "older",
                serverSeq = 9,
                serverTs = 201,
            )
        )

        assertEquals(10, store.getLastSeq("conversation-1"))
    }

    @Test
    fun backoffSequenceIsCapped() {
        val scheduler = ManualSyncScheduler(jitterValue = 0)
        val policy = SyncBackoffPolicy(
            initialDelayMillis = 100,
            maxDelayMillis = 500,
            multiplier = 2.0,
            jitterRatio = 0.0,
        )

        assertEquals(100, policy.delayMillis(0, scheduler))
        assertEquals(200, policy.delayMillis(1, scheduler))
        assertEquals(400, policy.delayMillis(2, scheduler))
        assertEquals(500, policy.delayMillis(3, scheduler))
        assertEquals(500, policy.delayMillis(4, scheduler))
    }

    @Test
    fun gapDetectedTriggersImmediateResubscribe() = runTest {
        val store = FakeOfflineMessageStore()
        val socket = FakeSyncSocket()
        val scheduler = ManualSyncScheduler()
        val engine = SyncEngine(
            store = store,
            socket = socket,
            scheduler = scheduler,
            backoffPolicy = SyncBackoffPolicy(initialDelayMillis = 100, maxDelayMillis = 100, jitterRatio = 0.0),
        )
        store.advanceCursor("conversation-1", 2)
        engine.start(this)
        runCurrent()

        engine.handleFrame(ServerToClient.CatchUpComplete(conversationId = "conversation-1", latestSeq = 4))
        runCurrent()

        val subscribes = socket.sentFrames.filterIsInstance<ClientToServer.Subscribe>()
        assertEquals(2, subscribes.size)
        assertEquals(ClientToServer.Subscribe("conversation-1", 2), subscribes.last())
        engine.stop()
        runCurrent()
    }

    @Test
    fun reconnectReplaysSubscribeForAllKnownConversations() = runTest {
        val store = FakeOfflineMessageStore()
        val socket = FakeSyncSocket()
        val scheduler = ManualSyncScheduler()
        val engine = SyncEngine(
            store = store,
            socket = socket,
            scheduler = scheduler,
            backoffPolicy = SyncBackoffPolicy(initialDelayMillis = 100, maxDelayMillis = 100, jitterRatio = 0.0),
        )
        store.advanceCursor("conversation-1", 3)
        store.advanceCursor("conversation-2", 8)

        engine.start(this)
        runCurrent()
        scheduler.releaseNext()
        runCurrent()

        val subscribes = socket.sentFrames.filterIsInstance<ClientToServer.Subscribe>()
        assertEquals(
            listOf(
                ClientToServer.Subscribe("conversation-1", 3),
                ClientToServer.Subscribe("conversation-2", 8),
                ClientToServer.Subscribe("conversation-1", 3),
                ClientToServer.Subscribe("conversation-2", 8),
            ),
            subscribes,
        )
        engine.stop()
        runCurrent()
    }

    @Test
    fun startIsIdempotent() = runTest {
        val store = FakeOfflineMessageStore()
        val socket = FakeSyncSocket()
        val scheduler = ManualSyncScheduler()
        val engine = SyncEngine(store = store, socket = socket, scheduler = scheduler)

        engine.start(this)
        engine.start(this)
        runCurrent()

        assertEquals(1, socket.connectAttempts)
        engine.stop()
        runCurrent()
    }

    @Test
    fun stopHaltsRetries() = runTest {
        val store = FakeOfflineMessageStore()
        val socket = FakeSyncSocket()
        val scheduler = ManualSyncScheduler()
        val engine = SyncEngine(
            store = store,
            socket = socket,
            scheduler = scheduler,
            backoffPolicy = SyncBackoffPolicy(initialDelayMillis = 100, maxDelayMillis = 100, jitterRatio = 0.0),
        )

        engine.start(this)
        runCurrent()
        engine.stop()
        scheduler.releaseNext()
        runCurrent()

        assertEquals(1, socket.connectAttempts)
        assertEquals(1, socket.disconnects)
    }
}

private class FakeSyncSocket : SyncWebSocketClient {
    private val incoming = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val sentFrames = mutableListOf<ClientToServer>()
    var sendSucceeds = true
    var connectAttempts = 0
    var disconnects = 0

    override val incomingServerFrames: SharedFlow<String> = incoming

    override suspend fun connectOnce(onConnected: suspend () -> Unit): Boolean {
        connectAttempts += 1
        onConnected()
        return true
    }

    override suspend fun sendClientFrame(frame: ClientToServer): Boolean {
        sentFrames.add(frame)
        return sendSucceeds
    }

    override fun disconnect() {
        disconnects += 1
    }
}

private class FakeOfflineMessageStore : OfflineMessageStore {
    private val messages = linkedMapOf<String, OfflineMessage>()
    private val cursors = mutableMapOf<String, Long>()
    private val version = MutableStateFlow(0)

    fun message(id: String): OfflineMessage? = messages[id]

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
        messages.values
            .filter { it.status == OfflineMessageStatus.PENDING }
            .sortedBy { it.createdAt }

    override suspend fun markStatus(id: String, status: OfflineMessageStatus) {
        messages[id]?.let { messages[id] = it.copy(status = status) }
        bump()
    }

    override suspend fun markAcked(clientMessageId: String, serverSeq: Long) {
        messages[clientMessageId]?.let {
            messages[clientMessageId] = it.copy(
                serverSeq = serverSeq,
                status = OfflineMessageStatus.DELIVERED,
            )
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

private fun pendingMessage(
    id: String,
    createdAt: Long,
    conversationId: String = "conversation-1",
) = OfflineMessage(
    id = id,
    conversationId = conversationId,
    senderId = "user-1",
    body = "hello",
    createdAt = createdAt,
    serverSeq = null,
    status = OfflineMessageStatus.PENDING,
)

private class ManualSyncScheduler(
    private val jitterValue: Long = 0,
) : SyncScheduler {
    val delays = mutableListOf<Long>()
    private val waiters = mutableListOf<CompletableDeferred<Unit>>()

    override suspend fun delay(milliseconds: Long) {
        delays.add(milliseconds)
        val waiter = CompletableDeferred<Unit>()
        waiters.add(waiter)
        waiter.await()
    }

    override fun jitter(maxInclusive: Long): Long =
        jitterValue.coerceAtMost(maxInclusive.coerceAtLeast(0))

    fun releaseNext() {
        waiters.removeFirstOrNull()?.complete(Unit)
    }
}
