package org.sankar.chatnow.chat

import kotlinx.coroutines.flow.Flow

class OfflineThreadController(
    private val repository: MessageRepository,
) {
    fun observeMessages(conversationId: String): Flow<List<OfflineMessage>> =
        repository.observeOfflineMessages(conversationId)

    suspend fun sendMessage(conversationId: String, body: String): OfflineMessage =
        repository.sendMessage(conversationId, body)

    suspend fun retryMessage(clientMessageId: String) {
        repository.retryOfflineMessage(clientMessageId)
    }
}
