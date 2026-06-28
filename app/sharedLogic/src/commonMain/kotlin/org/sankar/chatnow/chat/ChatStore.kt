package org.sankar.chatnow.chat

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/**
 * Navigation state for the chat feature.
 */
sealed class ChatScreen {
    /** List of conversations. */
    data object ConversationList : ChatScreen()

    /** Pick a contact to start a conversation. */
    data object ContactPicker : ChatScreen()

    /** Active chat room. */
    data class ChatRoom(
        val conversationId: String,
        val title: String,
    ) : ChatScreen()
}

/**
 * One-time effects emitted by [ChatStore].
 * These are not persistent state — they fire once and are consumed by the UI.
 */
sealed interface ChatEffect {
    data class ShowError(val message: String) : ChatEffect
}

/**
 * Overall chat state managed by [ChatStore].
 */
data class ChatState(
    val screen: ChatScreen = ChatScreen.ConversationList,
    val conversations: List<ConversationDto> = emptyList(),
    val messages: Map<String, List<MessageDto>> = emptyMap(),
    val contacts: List<UserProfileDto> = emptyList(),
    val conversationNames: Map<String, String> = emptyMap(),
    val isLoading: Boolean = false,
    val isConnected: Boolean = false,
    val typingUsers: Map<String, String> = emptyMap(), // conversationId → phone of typing user
)

/**
 * Platform-agnostic state machine for the chat feature.
 *
 * Follows the same pattern as [org.sankar.chatnow.auth.AuthStore].
 * Exposes [StateFlow]s that can be consumed on Android (via ViewModel)
 * and iOS (via SKIE's AsyncSequence bridge).
 */
class ChatStore(
    private val repository: ChatRepository,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
) {
    private val _state = MutableStateFlow(ChatState())
    val state: StateFlow<ChatState> = _state.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _effects = MutableSharedFlow<ChatEffect>(extraBufferCapacity = 1)
    val effects: SharedFlow<ChatEffect> = _effects.asSharedFlow()

    // ─── Initialization ─────────────────────────────────────────────────────

    fun start() {
        connectWebSocket()
        loadConversations()
        loadContacts()
    }

    fun stop() {
        repository.disconnectWebSocket()
        scope.cancel()
    }

    // ─── Screen Navigation ──────────────────────────────────────────────────

    fun navigateToConversationList() {
        _state.update { it.copy(screen = ChatScreen.ConversationList) }
    }

    fun navigateToContactPicker() {
        _state.update { it.copy(screen = ChatScreen.ContactPicker) }
    }

    fun navigateToChatRoom(conversationId: String) {
        scope.launch {
            val title = _state.value.conversationNames[conversationId]
                ?: repository.getMessages(conversationId, limit = 1).let { conversationId }
            _state.update { it.copy(screen = ChatScreen.ChatRoom(conversationId, title)) }
            loadMessages(conversationId)
        }
    }

    // ─── Data Loading ───────────────────────────────────────────────────────

    fun loadConversations() {
        scope.launch {
            _isLoading.value = true
            val conversations = repository.getConversations()
            // Build name map
            val nameMap = mutableMapOf<String, String>()
            // Get titles for all conversations
            _state.update {
                it.copy(
                    conversations = conversations,
                    isLoading = false,
                )
            }
        }
    }

    fun loadMessages(conversationId: String) {
        scope.launch {
            val response = repository.getMessages(conversationId)
            _state.update { state ->
                val updatedMessages = state.messages + (conversationId to response.messages)
                state.copy(messages = updatedMessages)
            }
        }
    }

    fun loadMoreMessages(conversationId: String) {
        scope.launch {
            val current = _state.value.messages[conversationId] ?: return@launch
            val oldestId = current.firstOrNull()?.id
            val response = repository.getMessages(conversationId, beforeId = oldestId)
            if (response.messages.isNotEmpty()) {
                val all = response.messages + current
                _state.update { it.copy(messages = it.messages + (conversationId to all)) }
            }
        }
    }

    fun loadContacts() {
        scope.launch {
            val users = repository.getRegisteredUsers()
            _state.update { it.copy(contacts = users) }
        }
    }

    fun searchContacts(query: String) {
        scope.launch {
            val users = if (query.isBlank()) repository.getRegisteredUsers()
            else repository.searchUsers(query)
            _state.update { it.copy(contacts = users) }
        }
    }

    // ─── Actions ────────────────────────────────────────────────────────────

    fun createConversation(participantPhone: String) {
        scope.launch {
            _isLoading.value = true
            val conversation = repository.createConversation(participantPhone)
            if (conversation != null) {
                _state.update {
                    it.copy(
                        conversations = listOf(conversation) + it.conversations,
                        isLoading = false,
                        screen = ChatScreen.ChatRoom(conversation.id, participantPhone),
                    )
                }
                loadMessages(conversation.id)
            } else {
                _state.update { it.copy(isLoading = false) }
                _effects.tryEmit(ChatEffect.ShowError("Failed to create conversation"))
            }
        }
    }

    fun sendMessage(conversationId: String, text: String?, attachments: List<AttachmentPayload> = emptyList()) {
        scope.launch {
            val message = repository.sendMessage(conversationId, text, attachments)
            if (message != null) {
                _state.update { state ->
                    val currentMessages = state.messages[conversationId] ?: emptyList()
                    val updatedMessages = state.messages + (conversationId to (currentMessages + message))
                    state.copy(messages = updatedMessages)
                }
                // Refresh conversation list to update last message preview
                loadConversations()
            }
        }
    }

    fun markRead(conversationId: String, messageId: String) {
        scope.launch {
            repository.markRead(conversationId, messageId)
        }
    }

    fun sendTyping(conversationId: String) {
        scope.launch {
            repository.sendTyping(conversationId)
        }
    }

    /** Clear any displayed error. */
    fun clearError() {
        // No-op: errors are now one-shot effects, not persistent state.
    }

    // ─── WebSocket ──────────────────────────────────────────────────────────

    private fun connectWebSocket() {
        repository.connectWebSocket(scope)

        scope.launch {
            repository.incomingFrames.collect { frame ->
                handleIncomingFrame(frame)
            }
        }
    }

    private suspend fun handleIncomingFrame(frame: WsFrame) {
        when (frame.type) {
            "new_message" -> {
                val message = frame.message ?: return
                _state.update { state ->
                    val currentMessages = state.messages[message.conversationId] ?: emptyList()
                    val updated = state.messages + (message.conversationId to (currentMessages + message))
                    state.copy(messages = updated)
                }
                // Refresh conversation list for last message updates
                loadConversations()
            }
            "message_status" -> {
                // Status updates handled by refreshing messages
                loadConversations()
            }
            "conversation_created" -> {
                val conversation = frame.conversation ?: return
                _state.update { state ->
                    state.copy(conversations = listOf(conversation) + state.conversations)
                }
            }
            "typing" -> {
                val convId = frame.conversationId ?: return
                val phone = frame.senderPhone ?: return
                _state.update { it.copy(typingUsers = it.typingUsers + (convId to phone)) }
                // Clear typing indicator after 3 seconds (separate coroutine so collector isn't blocked)
                scope.launch {
                    delay(3000)
                    _state.update { it.copy(typingUsers = it.typingUsers - convId) }
                }
            }
            "poll_updated" -> {
                // Refresh messages to get updated poll results
                val convId = findConversationForAttachment(frame.attachmentId ?: return)
                if (convId != null) loadMessages(convId)
            }
            "pong" -> {
                _state.update { it.copy(isConnected = true) }
            }
        }
    }

    private fun findConversationForAttachment(attachmentId: String): String? {
        for ((convId, messages) in _state.value.messages) {
            for (msg in messages) {
                if (msg.attachments.any { it.id == attachmentId }) return convId
            }
        }
        return null
    }
}
