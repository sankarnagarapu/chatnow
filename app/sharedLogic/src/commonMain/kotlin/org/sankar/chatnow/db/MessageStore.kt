package org.sankar.chatnow.db

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.sankar.chatnow.chat.AttachmentDto
import org.sankar.chatnow.chat.LocalMessage
import org.sankar.chatnow.chat.toLocalMessage

/**
 * Abstraction over local message persistence.
 * Android/iOS/JVM: backed by SQLDelight.
 * JS: backed by in-memory HashMap.
 */
interface MessageStore {
    fun observeMessages(conversationId: String): Flow<List<LocalMessage>>
    suspend fun saveMessage(message: LocalMessage)
    suspend fun saveMessages(messages: List<LocalMessage>)
    suspend fun updateStatusByLocalId(localId: String, status: String)
    suspend fun updateStatusByServerId(serverId: String, status: String)
    suspend fun linkServerId(localId: String, serverId: String)
    suspend fun updateSendError(localId: String, error: String?)
    suspend fun updateSendQueueRetry(localId: String, error: String?, nextRetryAt: String?)
    suspend fun getPendingSends(): List<LocalMessage>
    suspend fun enqueueSend(localId: String)
    suspend fun dequeueSend(localId: String)
    suspend fun getMessagesBefore(conversationId: String, beforeEpoch: Long, limit: Int): List<LocalMessage>
    suspend fun getLatestMessage(conversationId: String): LocalMessage?
    suspend fun getConversationIds(): List<String>
    suspend fun getMessageByLocalId(localId: String): LocalMessage?
    suspend fun getMessageByServerId(serverId: String): LocalMessage?
}

/** Shared SQLDelight-backed implementation for Android/iOS/JVM. */
internal class SqlDelightMessageStore(internal val database: ChatNowDatabase) : MessageStore {
    private val queries = database.chatNowQueries

    override fun observeMessages(conversationId: String): Flow<List<LocalMessage>> {
        return queries.selectMessagesByConversation(conversationId, 200L, 0L)
            .asFlow()
            .mapToList(Dispatchers.Default)
            .map { list -> list.map { it.toLocalMessage() }.reversed() }
    }

    override suspend fun saveMessage(message: LocalMessage) = withContext(Dispatchers.Default) {
        queries.transaction { insertMsg(message) }
        Unit
    }

    override suspend fun saveMessages(messages: List<LocalMessage>) = withContext(Dispatchers.Default) {
        queries.transaction { for (msg in messages) insertMsg(msg) }
        Unit
    }

    override suspend fun updateStatusByLocalId(localId: String, status: String) = withContext(Dispatchers.Default) {
        queries.updateStatusByLocalId(status, localId)
        Unit
    }

    override suspend fun updateStatusByServerId(serverId: String, status: String) = withContext(Dispatchers.Default) {
        queries.updateStatusByServerId(status, serverId)
        Unit
    }

    override suspend fun linkServerId(localId: String, serverId: String) = withContext(Dispatchers.Default) {
        queries.linkServerId(serverId, localId)
        Unit
    }

    override suspend fun updateSendError(localId: String, error: String?) = withContext(Dispatchers.Default) {
        queries.updateSendError(error, localId)
        Unit
    }

    override suspend fun updateSendQueueRetry(
        localId: String,
        error: String?,
        nextRetryAt: String?,
    ) = withContext(Dispatchers.Default) {
        queries.updateSendQueueRetry(error, nextRetryAt, localId)
        Unit
    }

    override suspend fun getPendingSends(): List<LocalMessage> = withContext(Dispatchers.Default) {
        queries.selectPendingSends(kotlinx.datetime.Clock.System.now().toString())
            .executeAsList().map { it.toLocalMessage() }
    }

    override suspend fun enqueueSend(localId: String) = withContext(Dispatchers.Default) {
        queries.insertSendQueue(localId, 0L, null, null, kotlinx.datetime.Clock.System.now().toString())
        Unit
    }

    override suspend fun dequeueSend(localId: String) = withContext(Dispatchers.Default) {
        queries.deleteFromSendQueue(localId)
        Unit
    }

    override suspend fun getMessagesBefore(
        conversationId: String,
        beforeEpoch: Long,
        limit: Int,
    ): List<LocalMessage> = withContext(Dispatchers.Default) {
        queries.selectMessagesBefore(conversationId, beforeEpoch, limit.toLong())
            .executeAsList().map { it.toLocalMessage() }
    }

    override suspend fun getLatestMessage(conversationId: String): LocalMessage? = withContext(Dispatchers.Default) {
        queries.selectLatestMessage(conversationId).executeAsOneOrNull()?.toLocalMessage()
    }

    override suspend fun getConversationIds(): List<String> = withContext(Dispatchers.Default) {
        queries.selectConversationIds().executeAsList()
    }

    override suspend fun getMessageByLocalId(localId: String): LocalMessage? = withContext(Dispatchers.Default) {
        queries.getMessageByLocalId(localId).executeAsOneOrNull()?.toLocalMessage()
    }

    override suspend fun getMessageByServerId(serverId: String): LocalMessage? = withContext(Dispatchers.Default) {
        queries.getMessageByServerId(serverId).executeAsOneOrNull()?.toLocalMessage()
    }

    private fun insertMsg(message: LocalMessage) {
        @Suppress("UNUSED_EXPRESSION")
        queries.insertLocalMessage(
            local_id = message.localId,
            server_id = message.serverId,
            conversation_id = message.conversationId,
            sender_phone = message.senderPhone,
            text_content = message.text,
            reply_to_local_id = message.replyToLocalId,
            reply_to_server_id = message.replyToServerId,
            status = message.status.serverName,
            created_at = message.createdAt,
            edited_at = message.editedAt,
            deleted_at = message.deletedAt,
            attachments_json = serializeAtts(message.attachments),
            send_error = message.sendError,
            created_at_epoch = message.createdAtEpoch,
        )
    }
}

private val msgJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

private fun serializeAtts(attachments: List<AttachmentDto>): String =
    msgJson.encodeToString(attachments)

expect fun createMessageStore(): MessageStore
