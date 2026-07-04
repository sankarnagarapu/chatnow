package org.sankar.chatnow

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import org.sankar.chatnow.auth.*
import org.sankar.chatnow.back.SystemBackHandler
import org.sankar.chatnow.chat.*
import org.sankar.chatnow.theme.*

@Composable
@Preview
fun App(
    serverUrl: String = getPlatform().defaultServerUrl,
    onPhoneHint: ((onResult: (String) -> Unit) -> Unit)? = null,
    biometricAuth: BiometricAuth? = null,
) {
    val authRepository = remember { AuthRepository(serverUrl = serverUrl) }
    val viewModel: AuthViewModel = viewModel { AuthViewModel(authRepository, biometricAuth) }
    val themeManager = remember { ThemeManager() }

    val authState by viewModel.state.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()

    var themeMode by remember { mutableStateOf(themeManager.getMode()) }

    AppTheme(themeMode = themeMode) {
        val backgroundColor = MaterialTheme.colorScheme.background

        AnimatedContent(
            targetState = authState,
            transitionSpec = {
                slideInHorizontally { it } togetherWith
                        slideOutHorizontally { -it }
            },
            label = "auth_screen_transition",
        ) { state ->
            when (state) {
                is AuthState.Unauthenticated -> {
                    PhoneInputScreen(
                        isLoading = isLoading,
                        error = null,
                        onSubmit = { phone, isRecovery -> viewModel.submitPhone(phone, isRecovery) },
                        onPhoneHint = onPhoneHint,
                    )
                }

                is AuthState.LoggingIn -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(backgroundColor)
                            .systemBarsPadding(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Text("Signing you in\u2026", color = MaterialTheme.colorScheme.onBackground, fontSize = 14.sp)
                        }
                    }
                }

                is AuthState.BiometricRequired -> {
                    BiometricPromptScreen(
                        phoneNumber = state.phoneNumber,
                        onAuthenticate = { viewModel.authenticateWithBiometrics() },
                        onSkip = { viewModel.goBack() },
                        onThemeToggle = { toggleTheme(themeMode, themeManager) { newMode -> themeMode = newMode } },
                    )
                }

                is AuthState.Authenticated -> {
                    val chatViewModel: ChatViewModel = viewModel {
                        val chatRepository = ChatRepository(
                            serverUrl = serverUrl,
                            getAccessToken = { authRepository.getAccessToken() },
                        )
                        val wsClient = ChatWebSocketClient(
                            serverUrl = serverUrl,
                            getAccessToken = { authRepository.getAccessToken() },
                        )
                        ChatViewModel(chatRepository, wsClient)
                    }
                    MainChatScreen(
                        phoneNumber = state.phoneNumber,
                        chatViewModel = chatViewModel,
                    )
                }

                is AuthState.Error -> {
                    PhoneInputScreen(
                        isLoading = false,
                        error = state.message,
                        onSubmit = { phone, isRecovery -> viewModel.submitPhone(phone, isRecovery) },
                        onPhoneHint = onPhoneHint,
                    )
                }
            }
        }
    }
}

// ─── Theme toggle helper ──────────────────────────────────────────────────────

private fun toggleTheme(
    current: ThemeMode,
    manager: ThemeManager,
    onChanged: (ThemeMode) -> Unit,
) {
    val next = when (current) {
        ThemeMode.LIGHT -> ThemeMode.DARK
        ThemeMode.DARK -> ThemeMode.DEVICE
        ThemeMode.DEVICE -> ThemeMode.LIGHT
    }
    manager.setMode(next)
    onChanged(next)
}

// ─── Screens ──────────────────────────────────────────────────────────────────

@Composable
private fun BiometricPromptScreen(
    phoneNumber: String,
    onAuthenticate: () -> Unit,
    onSkip: () -> Unit,
    onThemeToggle: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding()) {
        // Theme toggle — top-right
        IconButton(
            onClick = onThemeToggle,
            modifier = Modifier.align(Alignment.TopEnd).padding(16.dp),
        ) {
            when (CurrentThemeMode) {
                ThemeMode.LIGHT -> Icon(Icons.Default.LightMode, "Light mode", tint = MaterialTheme.colorScheme.onSurface)
                ThemeMode.DARK -> Icon(Icons.Default.DarkMode, "Dark mode", tint = MaterialTheme.colorScheme.onSurface)
                ThemeMode.DEVICE -> Icon(Icons.Default.BrightnessAuto, "Follow device", tint = MaterialTheme.colorScheme.onSurface)
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp).align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Surface(
                modifier = Modifier.size(80.dp),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.primary,
            ) {
                Icon(
                    imageVector = Icons.Default.Email,
                    contentDescription = null,
                    modifier = Modifier.padding(20.dp),
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Welcome back", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                Text(phoneNumber, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                Spacer(Modifier.height(4.dp))
                Text("Authenticate to sign in instantly", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }

            Button(
                onClick = onAuthenticate,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) {
                Text("Sign in", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            }

            TextButton(onClick = onSkip) {
                Text("Use a different account", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun MainChatScreen(
    phoneNumber: String,
    chatViewModel: ChatViewModel,
) {
    val state by chatViewModel.state.collectAsStateWithLifecycle()
    val isLoading by chatViewModel.isLoading.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val inviteContact = rememberInviteContactLauncher()
    LaunchedEffect(phoneNumber) {
        chatViewModel.setCurrentUserId(phoneNumber)
    }
    val requestContactsPermission = rememberContactsPermissionRequester { granted ->
        chatViewModel.navigateToContactPicker()
        chatViewModel.loadContacts()
        if (!granted) {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("Contacts permission is needed to show device contacts")
            }
        }
    }

    // Consume one-shot effects (errors, etc.)
    LaunchedEffect(Unit) {
        chatViewModel.effects.collect { effect ->
            when (effect) {
                is ChatEffect.ShowError -> {
                    snackbarHostState.showSnackbar(effect.message)
                }
            }
        }
    }

    // System back pops the back stack. BackHandler fires innermost first,
    // so ChatRoomScreen's bottom-sheet dismiss fires before this.
    SystemBackHandler(enabled = true) {
        chatViewModel.popBackStack()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Render the top item of the back stack.
        // Keys are the hash of the list so AnimatedContent re-keys on push/pop.
        val currentScreen = state.backStack.last()
        AnimatedContent(
            targetState = currentScreen,
            transitionSpec = {
                slideInHorizontally { it } togetherWith
                        slideOutHorizontally { -it }
            },
            label = "chat_nav",
        ) { screen ->
            when (screen) {
                is ChatScreen.ConversationList -> {
                    ConversationListScreen(
                        conversations = state.conversations,
                        onConversationClick = { conv ->
                            chatViewModel.navigateToChatRoom(conv.id)
                        },
                        onFabClick = { requestContactsPermission() },
                    )
                }

                is ChatScreen.ContactPicker -> {
                    ContactPickerScreen(
                        contacts = state.contacts,
                        onContactClick = { contact ->
                            chatViewModel.createConversation(contact.phoneNumber)
                        },
                        onInviteClick = inviteContact,
                        onBackClick = { chatViewModel.popBackStack() },
                        onSearchQuery = { chatViewModel.searchContacts(it) },
                    )
                }

                is ChatScreen.ChatRoom -> {
                    val offlineMessages by remember(screen.conversationId) {
                        chatViewModel.observeOfflineMessages(screen.conversationId)
                    }.collectAsStateWithLifecycle(initialValue = emptyList())
                    ChatRoomScreen(
                        conversationId = screen.conversationId,
                        title = screen.title,
                        messages = offlineMessages,
                        currentUserPhone = phoneNumber,
                        onBackClick = { chatViewModel.popBackStack() },
                        onSendMessage = { text ->
                            chatViewModel.sendMessage(screen.conversationId, text)
                        },
                        onSendAttachment = { attachment ->
                            chatViewModel.sendMessage(screen.conversationId, null, listOf(attachment))
                        },
                        onMarkRead = { messageId ->
                            chatViewModel.markRead(screen.conversationId, messageId)
                        },
                        onSendTyping = {
                            chatViewModel.sendTyping(screen.conversationId)
                        },
                        onRetryMessage = { clientMessageId ->
                            chatViewModel.retryOfflineMessage(clientMessageId)
                        },
                    )
                }
            }
        }

        // Loading overlay
        if (isLoading) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        }

        // Error snackbar overlaid at the bottom
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}
