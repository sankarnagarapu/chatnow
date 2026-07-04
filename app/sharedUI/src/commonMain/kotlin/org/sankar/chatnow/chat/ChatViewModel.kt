package org.sankar.chatnow.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.sankar.chatnow.db.createOfflineMessageStore

/**
 * Android ViewModel bridge — wraps [ChatStore] so the same shared logic
 * is used on Android and Desktop.
 *
 * Follows the same pattern as [org.sankar.chatnow.auth.AuthViewModel].
 */
class ChatViewModel(
    repository: ChatRepository,
    webSocketClient: ChatWebSocketClient,
    offlineThreadController: OfflineThreadController? = null,
) : ViewModel() {

    private val store = ChatStore(repository, webSocketClient)
    private var currentUserId: String? = null
    private val offlineThreadController = offlineThreadController
        ?: OfflineThreadController(
            MessageRepository(
                offlineStore = createOfflineMessageStore(),
                currentUserId = { currentUserId },
            )
        )

    val state: StateFlow<ChatState> = store.state
    val isLoading: StateFlow<Boolean> = store.isLoading
    val effects: SharedFlow<ChatEffect> = store.effects

    init { store.start() }

    override fun onCleared() {
        super.onCleared()
        store.stop()
    }

    // Navigation (back-stack-based)
    fun navigateTo(screen: ChatScreen) = store.navigateTo(screen)
    fun popBackStack() = store.popBackStack()
    fun navigateToConversationList() = store.navigateToConversationList()
    fun navigateToContactPicker() = store.navigateToContactPicker()
    fun navigateToChatRoom(conversationId: String) = store.navigateToChatRoom(conversationId)

    // Data
    fun loadConversations() = store.loadConversations()
    fun loadContacts() = store.loadContacts()
    fun searchContacts(query: String) = store.searchContacts(query)
    fun observeOfflineMessages(conversationId: String) =
        offlineThreadController.observeMessages(conversationId)
    fun setCurrentUserId(userId: String) {
        currentUserId = userId
    }

    // Actions
    fun createConversation(participantPhone: String) = store.createConversation(participantPhone)
    fun sendMessage(conversationId: String, text: String?, attachments: List<AttachmentPayload> = emptyList()) {
        if (attachments.isEmpty() && !text.isNullOrBlank()) {
            viewModelScope.launch {
                offlineThreadController.sendMessage(conversationId, text)
            }
        } else {
            store.sendMessage(conversationId, text, attachments)
        }
    }
    fun retryOfflineMessage(clientMessageId: String) {
        viewModelScope.launch {
            offlineThreadController.retryMessage(clientMessageId)
        }
    }
    fun markRead(conversationId: String, messageId: String) = store.markRead(conversationId, messageId)
    fun sendTyping(conversationId: String) = store.sendTyping(conversationId)
    fun clearError() = store.clearError()
}
