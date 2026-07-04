package org.sankar.chatnow.chat

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.sankar.chatnow.back.SystemBackHandler

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatRoomScreen(
    conversationId: String,
    title: String,
    messages: List<OfflineMessage>,
    currentUserPhone: String,
    onBackClick: () -> Unit,
    onSendMessage: (String?) -> Unit,
    onSendAttachment: (AttachmentPayload) -> Unit,
    onMarkRead: (String) -> Unit,
    onSendTyping: () -> Unit,
    onRetryMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()

    // Auto-scroll to bottom when new messages arrive
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    // Mark last message as read
    LaunchedEffect(messages.lastOrNull()?.id) {
        val lastId = messages.lastOrNull()?.id ?: return@LaunchedEffect
        onMarkRead(lastId)
    }

    var textInput by remember { mutableStateOf("") }
    var showAttachmentSheet by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = title,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
        bottomBar = {
            MessageComposer(
                text = textInput,
                onTextChange = {
                    textInput = it
                    if (it.isNotEmpty()) onSendTyping()
                },
                onSend = {
                    if (textInput.isNotBlank()) {
                        onSendMessage(textInput)
                        textInput = ""
                    }
                },
                onAttachmentClick = { showAttachmentSheet = true },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (messages.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Chat,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                    )
                    Text(
                        "Send a message to start chatting",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp,
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(messages, key = { it.id }) { message ->
                    MessageBubble(
                        message = message,
                        isOwn = message.senderId == currentUserPhone,
                        onRetry = { onRetryMessage(message.id) },
                    )
                }
            }
        }
    }

    // Contact picker launcher for "Share Contact" attachment
    val launchContactPicker = rememberContactPickerLauncher { contact ->
        onSendAttachment(contact)
    }

    // Attachment bottom sheet
    // Dismiss bottom sheet on system back first, then let outer handler navigate
    SystemBackHandler(enabled = showAttachmentSheet) {
        showAttachmentSheet = false
    }

    if (showAttachmentSheet) {
        AttachmentBottomSheet(
            onDismiss = { showAttachmentSheet = false },
            onLocationSelected = {
                showAttachmentSheet = false
                onSendAttachment(it)
            },
            onContactSelected = {
                showAttachmentSheet = false
                launchContactPicker()
            },
            onPollSelected = {
                showAttachmentSheet = false
                onSendAttachment(it)
            },
        )
    }
}

// ─── Previews ─────────────────────────────────────────────────────────────────

@Preview
@Composable
private fun ChatRoomScreenEmptyPreview() {
    org.sankar.chatnow.theme.AppTheme(themeMode = org.sankar.chatnow.theme.ThemeMode.LIGHT) {
        ChatRoomScreen(
            conversationId = "conv-1",
            title = "Alice",
            messages = emptyList(),
            currentUserPhone = "+1111111111",
            onBackClick = {},
            onSendMessage = {},
            onSendAttachment = {},
            onMarkRead = {},
            onSendTyping = {},
            onRetryMessage = {},
        )
    }
}
