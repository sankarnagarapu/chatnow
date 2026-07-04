package org.sankar.chatnow.chat

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.sankar.chatnow.contacts.ContactItem
import org.sankar.chatnow.contacts.DeviceContact
import org.sankar.chatnow.contacts.createContactReader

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
    val backStack: List<ChatScreen> = listOf(ChatScreen.ConversationList),
    val conversations: List<ConversationDto> = emptyList(),
    val messages: Map<String, List<MessageDto>> = emptyMap(),
    val contacts: List<ContactItem> = emptyList(),
    val conversationNames: Map<String, String> = emptyMap(),
    val isLoading: Boolean = false,
    val isConnected: Boolean = false,
    val typingUsers: Map<String, String> = emptyMap(), // conversationId → phone of typing user
) {
    /** Top of the back stack — the screen currently displayed. */
    val screen: ChatScreen get() = backStack.last()
}

fun initialChatState(): ChatState = ChatState()

/**
 * Platform-agnostic state machine for the chat feature.
 *
 * Follows the same pattern as [org.sankar.chatnow.auth.AuthStore].
 * Exposes [StateFlow]s that can be consumed on Android (via ViewModel)
 * and iOS (via SKIE's AsyncSequence bridge).
 */
class ChatStore(
    private val repository: ChatRepository,
    private val webSocketClient: ChatWebSocketClient,
    private val syncEngine: SyncEngine? = runCatching { createSyncEngine(webSocketClient) }.getOrNull(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
) {
    constructor(
        repository: ChatRepository,
        webSocketClient: ChatWebSocketClient,
    ) : this(
        repository = repository,
        webSocketClient = webSocketClient,
        syncEngine = runCatching { createSyncEngine(webSocketClient) }.getOrNull(),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    )

    private val _state = MutableStateFlow(ChatState())
    val state: StateFlow<ChatState> = _state.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _effects = MutableSharedFlow<ChatEffect>(extraBufferCapacity = 1)
    val effects: SharedFlow<ChatEffect> = _effects.asSharedFlow()

    private var cachedDeviceContacts: List<DeviceContact>? = null
    private var cachedRegisteredUsers: List<UserProfileDto>? = null
    private var loadContactsJob: Job? = null
    private var searchContactsJob: Job? = null

    // ─── Initialization ─────────────────────────────────────────────────────

    fun start() {
        connectWebSocket()
        syncEngine?.start(scope)
        loadConversations(showLoading = false)
    }

    fun stop() {
        syncEngine?.stop()
        webSocketClient.disconnect()
        scope.cancel()
    }

    // ─── Screen Navigation (back-stack-based, like Nav3 / NavigationStack) ──

    /** Push a screen onto the back stack (navigate forward). */
    fun navigateTo(screen: ChatScreen) {
        _state.update { it.copy(backStack = it.backStack + screen) }
    }

    /** Pop the last screen. Returns true if something was popped. */
    fun popBackStack(): Boolean {
        var didPop = false
        _state.update {
            if (it.backStack.size > 1) {
                didPop = true
                it.copy(backStack = it.backStack.dropLast(1))
            } else it
        }
        return didPop
    }

    /** Pop until [screen] is on top, or push it if not present. */
    fun navigateToConversationList() {
        _state.update { state ->
            val idx = state.backStack.indexOfLast { it is ChatScreen.ConversationList }
            if (idx >= 0 && idx < state.backStack.lastIndex) {
                state.copy(backStack = state.backStack.subList(0, idx + 1))
            } else state
        }
    }

    fun navigateToContactPicker() {
        navigateTo(ChatScreen.ContactPicker)
    }

    fun navigateToChatRoom(conversationId: String) {
        scope.launch {
            val title = _state.value.conversationNames[conversationId]
                ?: repository.getMessages(conversationId, limit = 1).let { conversationId }
            navigateTo(ChatScreen.ChatRoom(conversationId, title))
            loadMessages(conversationId)
        }
    }

    // ─── Data Loading ───────────────────────────────────────────────────────

    fun loadConversations(showLoading: Boolean = true) {
        scope.launch {
            if (showLoading) _isLoading.value = true
            val conversations = repository.getConversations()
            _state.update {
                it.copy(
                    conversations = conversations,
                    isLoading = false,
                )
            }
            if (showLoading) _isLoading.value = false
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
        loadContactsJob?.cancel()
        loadContactsJob = scope.launch {
            try {
                _isLoading.value = true
                val contacts = loadContactSnapshot()
                _state.update { it.copy(contacts = contacts, isLoading = false) }
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun searchContacts(query: String) {
        searchContactsJob?.cancel()
        searchContactsJob = scope.launch {
            delay(250)

            val normalizedQuery = query.trim()
            if (normalizedQuery.isBlank()) {
                val contacts = if (cachedDeviceContacts != null && cachedRegisteredUsers != null) {
                    mergeContacts(cachedDeviceContacts.orEmpty(), cachedRegisteredUsers.orEmpty())
                } else {
                    loadContactSnapshot()
                }
                _state.update { it.copy(contacts = contacts) }
                return@launch
            }

            val contacts = searchCachedContacts(normalizedQuery)
            _state.update { it.copy(contacts = contacts) }
        }
    }

    private suspend fun loadContactSnapshot(): List<ContactItem> {
        val deviceContacts = createContactReader()?.readContacts() ?: emptyList()
        val registeredUsers = repository.getRegisteredUsers()
        cachedDeviceContacts = deviceContacts
        cachedRegisteredUsers = registeredUsers
        return mergeContacts(deviceContacts, registeredUsers)
    }

    private suspend fun searchCachedContacts(query: String): List<ContactItem> {
        loadContactsJob?.takeIf { it.isActive }?.join()
        val deviceContacts = cachedDeviceContacts ?: (createContactReader()?.readContacts() ?: emptyList()).also {
            cachedDeviceContacts = it
        }
        val registeredUsers = cachedRegisteredUsers ?: repository.getRegisteredUsers().also {
            cachedRegisteredUsers = it
        }
        val queryLower = query.lowercase()
        val queryDigits = query.filter { it.isDigit() }

        val matchingDeviceContacts = deviceContacts.filter { contact ->
            val displayNameMatches = contact.displayName.lowercase().contains(queryLower)
            val phoneMatches = queryDigits.isNotEmpty() && contact.phoneNumber.filter { it.isDigit() }.contains(queryDigits)
            displayNameMatches || phoneMatches
        }

        val matchingRegisteredUsers = registeredUsers.filter { user ->
            val displayNameMatches = user.displayName?.lowercase()?.contains(queryLower) == true
            val phoneMatches = queryDigits.isNotEmpty() && user.phoneNumber.filter { it.isDigit() }.contains(queryDigits)
            displayNameMatches || phoneMatches
        }

        return mergeContacts(matchingDeviceContacts, matchingRegisteredUsers)
    }

    private fun mergeContacts(
        deviceContacts: List<DeviceContact>,
        registeredUsers: List<UserProfileDto>,
    ): List<ContactItem> {
        val registeredByPhoneKey = registeredUsers.associateBy { contactMatchKey(it.phoneNumber) }

        val fromDevice = deviceContacts.map { dc ->
            val serverUser = registeredByPhoneKey[contactMatchKey(dc.phoneNumber)]
            ContactItem(
                phoneNumber = serverUser?.phoneNumber ?: dc.phoneNumber,
                displayName = dc.displayName,
                isRegistered = serverUser != null,
            )
        }

        // Also include registered users not in device contacts
        val devicePhoneKeys = deviceContacts.map { contactMatchKey(it.phoneNumber) }.toSet()
        val serverOnly = registeredUsers
            .filter { contactMatchKey(it.phoneNumber) !in devicePhoneKeys }
            .map { ContactItem(
                phoneNumber = it.phoneNumber,
                displayName = it.displayName ?: it.phoneNumber,
                isRegistered = true,
            ) }

        return fromDevice + serverOnly
    }

    private fun contactMatchKey(phoneNumber: String): String {
        val digits = phoneNumber.filter { it.isDigit() }
        return if (digits.length > 10) digits.takeLast(10) else digits
    }

    // ─── Actions ────────────────────────────────────────────────────────────

    fun createConversation(participantPhone: String) {
        scope.launch {
            _isLoading.value = true
            try {
                val conversation = repository.createConversation(participantPhone)
                if (conversation != null) {
                    _state.update {
                        it.copy(
                            conversations = listOf(conversation) + it.conversations,
                            backStack = it.backStack + ChatScreen.ChatRoom(conversation.id, participantPhone),
                        )
                    }
                    _isLoading.value = false
                    loadMessages(conversation.id)
                } else {
                    _isLoading.value = false
                    _effects.tryEmit(ChatEffect.ShowError("Failed to create conversation. Check server connection."))
                }
            } catch (e: Exception) {
                _isLoading.value = false
                _effects.tryEmit(ChatEffect.ShowError("Error: ${e.message}"))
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
            webSocketClient.sendTyping(conversationId)
        }
    }

    /** Clear any displayed error. */
    fun clearError() {
        // No-op: errors are now one-shot effects, not persistent state.
    }

    // ─── WebSocket ──────────────────────────────────────────────────────────

    private fun connectWebSocket() {
        if (syncEngine == null) {
            webSocketClient.connect(scope)
        }

        scope.launch {
            webSocketClient.incomingFrames.collect { frame ->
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
