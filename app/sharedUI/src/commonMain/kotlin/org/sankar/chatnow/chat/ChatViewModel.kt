package org.sankar.chatnow.chat

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Android ViewModel bridge — wraps [ChatStore] so the same shared logic
 * is used on Android and Desktop.
 *
 * Follows the same pattern as [org.sankar.chatnow.auth.AuthViewModel].
 */
class ChatViewModel(
    repository: ChatRepository,
) : ViewModel() {

    private val store = ChatStore(repository)

    val state: StateFlow<ChatState> = store.state
    val isLoading: StateFlow<Boolean> = store.isLoading
    val effects: SharedFlow<ChatEffect> = store.effects

    init { store.start() }

    override fun onCleared() {
        super.onCleared()
        store.stop()
    }

    // Navigation
    fun navigateToConversationList() = store.navigateToConversationList()
    fun navigateToContactPicker() = store.navigateToContactPicker()
    fun navigateToChatRoom(conversationId: String) = store.navigateToChatRoom(conversationId)

    // Data
    fun loadConversations() = store.loadConversations()
    fun loadContacts() = store.loadContacts()
    fun searchContacts(query: String) = store.searchContacts(query)

    // Actions
    fun createConversation(participantPhone: String) = store.createConversation(participantPhone)
    fun sendMessage(conversationId: String, text: String?, attachments: List<AttachmentPayload> = emptyList()) =
        store.sendMessage(conversationId, text, attachments)
    fun markRead(conversationId: String, messageId: String) = store.markRead(conversationId, messageId)
    fun sendTyping(conversationId: String) = store.sendTyping(conversationId)
    fun clearError() = store.clearError()
}
