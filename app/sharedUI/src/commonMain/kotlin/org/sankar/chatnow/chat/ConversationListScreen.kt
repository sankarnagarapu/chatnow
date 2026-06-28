package org.sankar.chatnow.chat

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationListScreen(
    conversations: List<ConversationDto>,
    onConversationClick: (ConversationDto) -> Unit,
    onFabClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("ChatNow", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onFabClick,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Icon(Icons.Default.Add, contentDescription = "New chat")
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (conversations.isEmpty()) {
            // Empty state
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Chat,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                    )
                    Text(
                        "No conversations yet",
                        fontSize = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Tap + to start a new chat",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                items(conversations, key = { it.id }) { conversation ->
                    ConversationCard(
                        conversation = conversation,
                        onClick = { onConversationClick(conversation) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ConversationCard(
    conversation: ConversationDto,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Avatar circle
        Surface(
            modifier = Modifier.size(56.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = (conversation.name ?: conversation.participants.firstOrNull()?.take(2) ?: "?").uppercase(),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontSize = 18.sp,
                )
            }
        }

        Spacer(Modifier.width(16.dp))

        // Name + last message
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = conversation.name ?: conversation.participants.firstOrNull() ?: "Unknown",
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = conversation.lastMessage?.text ?: "Tap to start chatting",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.width(8.dp))

        // Timestamp + unread badge
        Column(horizontalAlignment = Alignment.End) {
            conversation.lastMessage?.let {
                Text(
                    text = formatTimestamp(it.createdAt),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (conversation.unreadCount > 0) {
                Spacer(Modifier.height(4.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary,
                ) {
                    Text(
                        text = if (conversation.unreadCount > 99) "99+" else conversation.unreadCount.toString(),
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }

    // Divider
    HorizontalDivider(
        modifier = Modifier.padding(start = 72.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
    )
}

/**
 * Simple timestamp formatter — returns a relative or short time string.
 */
private fun formatTimestamp(isoTimestamp: String): String {
    // For simplicity, just return the date portion or "now"
    return try {
        val parts = isoTimestamp.split("T")
        if (parts.size >= 2) parts[1].take(5) else isoTimestamp.take(10)
    } catch (_: Exception) { "now" }
}

// ─── Previews ─────────────────────────────────────────────────────────────────

@Preview
@Composable
private fun ConversationListScreenEmptyPreview() {
    org.sankar.chatnow.theme.AppTheme(themeMode = org.sankar.chatnow.theme.ThemeMode.LIGHT) {
        ConversationListScreen(
            conversations = emptyList(),
            onConversationClick = {},
            onFabClick = {},
        )
    }
}

@Preview
@Composable
private fun ConversationListScreenPopulatedPreview() {
    val sampleConvs = listOf(
        ConversationDto(
            id = "conv-1",
            type = "individual",
            participants = listOf("+1234567890"),
            name = "Alice",
            lastMessage = MessageDto(
                id = "msg-1",
                conversationId = "conv-1",
                senderPhone = "+1234567890",
                text = "Hey, are you coming to the party?",
                createdAt = "2026-06-28T14:30:00Z",
                attachments = emptyList(),
                status = null,
            ),
            unreadCount = 2,
            createdAt = "2026-06-28T14:00:00Z",
            updatedAt = "2026-06-28T14:30:00Z",
        ),
        ConversationDto(
            id = "conv-2",
            type = "individual",
            participants = listOf("+0987654321"),
            name = "Bob",
            lastMessage = null,
            unreadCount = 0,
            createdAt = "2026-06-27T10:00:00Z",
            updatedAt = "2026-06-27T10:00:00Z",
        ),
    )
    org.sankar.chatnow.theme.AppTheme(themeMode = org.sankar.chatnow.theme.ThemeMode.LIGHT) {
        ConversationListScreen(
            conversations = sampleConvs,
            onConversationClick = {},
            onFabClick = {},
        )
    }
}
