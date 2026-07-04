package org.sankar.chatnow.chat

data class OfflineMessage(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val body: String,
    val createdAt: Long,
    val serverSeq: Long?,
    val status: OfflineMessageStatus,
)

enum class OfflineMessageStatus {
    PENDING,
    SENT,
    DELIVERED,
    READ,
    FAILED;

    companion object {
        fun fromStorage(value: String): OfflineMessageStatus =
            entries.firstOrNull { it.name == value } ?: FAILED
    }
}

data class SyncState(
    val conversationId: String,
    val lastSeq: Long,
)

internal fun org.sankar.chatnow.db.Message.toOfflineMessage(): OfflineMessage =
    OfflineMessage(
        id = id,
        conversationId = conversation_id,
        senderId = sender_id,
        body = body,
        createdAt = created_at,
        serverSeq = server_seq,
        status = OfflineMessageStatus.fromStorage(status),
    )

internal fun org.sankar.chatnow.db.Sync_state.toSyncState(): SyncState =
    SyncState(
        conversationId = conversation_id,
        lastSeq = last_seq,
    )
