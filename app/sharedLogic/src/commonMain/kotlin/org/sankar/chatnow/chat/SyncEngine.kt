package org.sankar.chatnow.chat

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import org.sankar.chatnow.db.OfflineMessageStore
import kotlin.math.roundToLong
import kotlin.random.Random

sealed interface SyncEvent {
    data class GapDetected(
        val conversationId: String,
        val expectedSeq: Long,
        val actualSeq: Long,
    ) : SyncEvent

    data class UnknownFrameDropped(val rawFrame: String) : SyncEvent
}

class SyncEngine(
    private val store: OfflineMessageStore,
    private val socket: SyncWebSocketClient,
    private val log: (String) -> Unit = { message -> println(message) },
    private val scheduler: SyncScheduler = CoroutineSyncScheduler,
    private val backoffPolicy: SyncBackoffPolicy = SyncBackoffPolicy(),
) {
    private var ownedScope: CoroutineScope? = null
    private var lifecycleScope: CoroutineScope? = null
    private var connectionJob: Job? = null
    private var pendingJob: Job? = null
    private var receiveJob: Job? = null
    private var eventJob: Job? = null
    private val inFlightSends = mutableSetOf<String>()

    private val _events = MutableSharedFlow<SyncEvent>(replay = 16)
    val events: SharedFlow<SyncEvent> = _events.asSharedFlow()

    fun start(scope: CoroutineScope? = null) {
        if (connectionJob?.isActive == true) return
        val actualScope = scope ?: CoroutineScope(SupervisorJob() + Dispatchers.Default).also {
            ownedScope = it
        }
        lifecycleScope = actualScope
        connectionJob = actualScope.launch { runConnectionLoop() }
        pendingJob = actualScope.launch {
            store.observePendingMessages().collect {
                drainOutbox()
            }
        }
        receiveJob = actualScope.launch {
            socket.incomingServerFrames.collect { text ->
                handleRawFrame(text)
            }
        }
        eventJob = actualScope.launch {
            events.collect { event ->
                if (event is SyncEvent.GapDetected) {
                    resubscribe(event.conversationId)
                }
            }
        }
    }

    fun stop() {
        connectionJob?.cancel()
        pendingJob?.cancel()
        receiveJob?.cancel()
        eventJob?.cancel()
        socket.disconnect()
        ownedScope?.cancel()
        connectionJob = null
        pendingJob = null
        receiveJob = null
        eventJob = null
        ownedScope = null
        lifecycleScope = null
    }

    fun onConnectivityAvailable() {
        val scope = lifecycleScope ?: return
        if (connectionJob?.isActive == true) return
        connectionJob = scope.launch { runConnectionLoop() }
    }

    private suspend fun runConnectionLoop() {
        var attempt = 0
        while (true) {
            val connected = socket.connectOnce {
                attempt = 0
                onConnected()
            }
            val delayMillis = backoffPolicy.delayMillis(attempt, scheduler)
            attempt += 1
            log("Sync socket disconnected; retrying in ${delayMillis}ms (connected=$connected)")
            scheduler.delay(delayMillis)
        }
    }

    suspend fun onConnected() {
        sendSubscriptions()
        drainOutbox()
    }

    suspend fun handleRawFrame(text: String) {
        val frame = try {
            decodeServerFrame(text)
        } catch (_: SerializationException) {
            log("Dropping unknown or incompatible server frame: $text")
            _events.tryEmit(SyncEvent.UnknownFrameDropped(text))
            return
        }
        handleFrame(frame)
    }

    suspend fun handleFrame(frame: ServerToClient) {
        when (frame) {
            is ServerToClient.Ack -> {
                store.markAcked(frame.clientMessageId, frame.serverSeq)
                store.advanceCursor(frame.conversationId, frame.serverSeq)
            }

            is ServerToClient.NewMessage -> {
                val messageId = frame.clientMessageId ?: frame.id
                store.upsertServerMessage(
                    OfflineMessage(
                        id = messageId,
                        conversationId = frame.conversationId,
                        senderId = frame.senderId,
                        body = frame.body,
                        createdAt = frame.serverTs,
                        serverSeq = frame.serverSeq,
                        status = OfflineMessageStatus.DELIVERED,
                    )
                )
                store.advanceCursor(frame.conversationId, frame.serverSeq)
            }

            is ServerToClient.CatchUpComplete -> {
                val appliedSeq = store.getLastSeq(frame.conversationId)
                if (appliedSeq != frame.latestSeq) {
                    log("Gap detected for ${frame.conversationId}: applied=$appliedSeq latest=${frame.latestSeq}")
                    _events.tryEmit(
                        SyncEvent.GapDetected(
                            conversationId = frame.conversationId,
                            expectedSeq = frame.latestSeq,
                            actualSeq = appliedSeq,
                        )
                    )
                }
            }

            is ServerToClient.Reject -> {
                val reason = normalizeRejectReason(frame.reason)
                if (reason == RejectCode.INTERNAL_ERROR && frame.reason != RejectCode.INTERNAL_ERROR) {
                    log("Unknown reject reason '${frame.reason}', treating as ${RejectCode.INTERNAL_ERROR}")
                }
                store.markRejected(frame.clientMessageId)
            }

            is ServerToClient.Receipt -> {
                if (frame.status == ReceiptStatus.READ) {
                    store.advanceCursor(frame.conversationId, frame.upToSeq)
                }
            }
        }
    }

    suspend fun drainOutbox() {
        val pendingMessages = store.getPendingMessages()
        for (message in pendingMessages) {
            if (!inFlightSends.add(message.id)) continue
            try {
                val sent = socket.sendClientFrame(
                    ClientToServer.SendMessage(
                        clientMessageId = message.id,
                        conversationId = message.conversationId,
                        body = message.body,
                        createdAt = message.createdAt,
                    )
                )
                if (sent) {
                    store.markStatus(message.id, OfflineMessageStatus.SENT)
                }
            } finally {
                inFlightSends.remove(message.id)
            }
        }
    }

    private suspend fun sendSubscriptions() {
        for (conversationId in store.getKnownConversationIds()) {
            resubscribe(conversationId)
        }
    }

    private suspend fun resubscribe(conversationId: String) {
        socket.sendClientFrame(
            ClientToServer.Subscribe(
                conversationId = conversationId,
                sinceSeq = store.getLastSeq(conversationId),
            )
        )
    }

    private fun normalizeRejectReason(reason: String): String {
        return when (reason) {
            RejectCode.INVALID_BODY,
            RejectCode.NOT_A_MEMBER,
            RejectCode.CONVERSATION_NOT_FOUND,
            RejectCode.RATE_LIMITED,
            RejectCode.PAYLOAD_TOO_LARGE,
            RejectCode.INTERNAL_ERROR -> reason
            else -> RejectCode.INTERNAL_ERROR
        }
    }
}

data class SyncBackoffPolicy(
    val initialDelayMillis: Long = 1_000,
    val maxDelayMillis: Long = 60_000,
    val multiplier: Double = 2.0,
    val jitterRatio: Double = 0.2,
) {
    fun delayMillis(attempt: Int, scheduler: SyncScheduler): Long {
        val exponential = (initialDelayMillis * power(multiplier, attempt)).roundToLong()
        val capped = exponential.coerceAtMost(maxDelayMillis)
        val jitterBound = (capped * jitterRatio).roundToLong()
        return capped + scheduler.jitter(jitterBound)
    }

    private fun power(base: Double, exponent: Int): Double {
        var result = 1.0
        repeat(exponent.coerceAtLeast(0)) {
            result *= base
        }
        return result
    }
}

interface SyncScheduler {
    suspend fun delay(milliseconds: Long)
    fun jitter(maxInclusive: Long): Long
}

object CoroutineSyncScheduler : SyncScheduler {
    override suspend fun delay(milliseconds: Long) {
        kotlinx.coroutines.delay(milliseconds)
    }

    override fun jitter(maxInclusive: Long): Long {
        if (maxInclusive <= 0) return 0
        return Random.nextLong(from = 0, until = maxInclusive + 1)
    }
}
