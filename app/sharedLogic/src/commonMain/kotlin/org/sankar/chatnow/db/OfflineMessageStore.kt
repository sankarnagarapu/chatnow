package org.sankar.chatnow.db

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.sankar.chatnow.chat.OfflineMessage
import org.sankar.chatnow.chat.OfflineMessageStatus
import org.sankar.chatnow.chat.SyncState
import org.sankar.chatnow.chat.toOfflineMessage
import org.sankar.chatnow.chat.toSyncState

interface OfflineMessageStore {
    fun observeMessages(conversationId: String): Flow<List<OfflineMessage>>
    fun observeAllMessages(): Flow<List<OfflineMessage>>
    fun observePendingMessages(): Flow<List<OfflineMessage>>
    suspend fun insertPending(message: OfflineMessage)
    suspend fun getPendingMessages(): List<OfflineMessage>
    suspend fun markStatus(id: String, status: OfflineMessageStatus)
    suspend fun markAcked(clientMessageId: String, serverSeq: Long)
    suspend fun markRejected(clientMessageId: String)
    suspend fun upsertServerMessage(message: OfflineMessage)
    suspend fun getSyncStates(): List<SyncState>
    suspend fun getKnownConversationIds(): List<String>
    suspend fun getLastSeq(conversationId: String): Long
    suspend fun advanceCursor(conversationId: String, serverSeq: Long)
}

internal class SqlDelightOfflineMessageStore(
    private val db: ChatNowDatabase,
) : OfflineMessageStore {
    private val queries = db.chatNowQueries

    override fun observeMessages(conversationId: String): Flow<List<OfflineMessage>> =
        queries.selectThreadMessages(conversationId)
            .asFlow()
            .mapToList(Dispatchers.Default)
            .map { rows -> rows.map { it.toOfflineMessage() } }

    override fun observeAllMessages(): Flow<List<OfflineMessage>> =
        queries.selectAllMessages()
            .asFlow()
            .mapToList(Dispatchers.Default)
            .map { rows -> rows.map { it.toOfflineMessage() } }

    override fun observePendingMessages(): Flow<List<OfflineMessage>> =
        queries.selectPendingMessages()
            .asFlow()
            .mapToList(Dispatchers.Default)
            .map { rows -> rows.map { it.toOfflineMessage() } }

    override suspend fun insertPending(message: OfflineMessage) = withContext(Dispatchers.Default) {
        queries.transaction {
            queries.insertPendingMessage(
                id = message.id,
                conversation_id = message.conversationId,
                sender_id = message.senderId,
                body = message.body,
                created_at = message.createdAt,
            )
        }
        Unit
    }

    override suspend fun getPendingMessages(): List<OfflineMessage> = withContext(Dispatchers.Default) {
        queries.selectPendingMessages().executeAsList().map { it.toOfflineMessage() }
    }

    override suspend fun markStatus(id: String, status: OfflineMessageStatus) = withContext(Dispatchers.Default) {
        queries.markMessageStatus(status.name, id)
        Unit
    }

    override suspend fun markAcked(clientMessageId: String, serverSeq: Long) = withContext(Dispatchers.Default) {
        queries.markAcked(serverSeq, clientMessageId)
        Unit
    }

    override suspend fun markRejected(clientMessageId: String) = withContext(Dispatchers.Default) {
        queries.markRejected(clientMessageId)
        Unit
    }

    override suspend fun upsertServerMessage(message: OfflineMessage) = withContext(Dispatchers.Default) {
        queries.upsertServerMessage(
            id = message.id,
            conversation_id = message.conversationId,
            sender_id = message.senderId,
            body = message.body,
            created_at = message.createdAt,
            server_seq = message.serverSeq,
            status = message.status.name,
        )
        Unit
    }

    override suspend fun getSyncStates(): List<SyncState> = withContext(Dispatchers.Default) {
        queries.selectSyncStates().executeAsList().map { it.toSyncState() }
    }

    override suspend fun getKnownConversationIds(): List<String> = withContext(Dispatchers.Default) {
        val fromState = queries.selectSyncStates().executeAsList().map { it.conversation_id }
        val fromMessages = queries.selectMessageConversationIds().executeAsList()
        (fromState + fromMessages).distinct()
    }

    override suspend fun getLastSeq(conversationId: String): Long = withContext(Dispatchers.Default) {
        queries.getSyncState(conversationId).executeAsOneOrNull() ?: 0L
    }

    override suspend fun advanceCursor(conversationId: String, serverSeq: Long) = withContext(Dispatchers.Default) {
        queries.transaction {
            queries.insertSyncStateIfAbsent(conversationId)
            val current = queries.getSyncState(conversationId).executeAsOneOrNull() ?: 0L
            if (serverSeq > current) {
                queries.setCursor(serverSeq, conversationId)
            }
        }
        Unit
    }
}

fun MessageStore.asOfflineMessageStore(): OfflineMessageStore {
    val sqlStore = this as? SqlDelightMessageStore
        ?: error("Offline sync requires the SQLDelight-backed message store on this target")
    return SqlDelightOfflineMessageStore(sqlStore.database)
}

expect fun createOfflineMessageStore(): OfflineMessageStore
