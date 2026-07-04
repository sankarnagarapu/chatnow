package org.sankar.chatnow.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun MessageBubble(
    message: OfflineMessage,
    isOwn: Boolean,
    onRetry: () -> Unit,
) {
    val alignment = if (isOwn) Alignment.End else Alignment.Start
    val backgroundColor = if (isOwn)
        MaterialTheme.colorScheme.primary
    else
        MaterialTheme.colorScheme.surfaceVariant
    val textColor = if (isOwn)
        MaterialTheme.colorScheme.onPrimary
    else
        MaterialTheme.colorScheme.onSurfaceVariant
    val shape = if (isOwn)
        RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp)
    else
        RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalAlignment = alignment,
    ) {
        Surface(
            shape = shape,
            color = backgroundColor,
            shadowElevation = 1.dp,
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text(
                    text = message.body,
                    color = textColor,
                    fontSize = 15.sp,
                )

                // Timestamp + status
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatShortTime(message.createdAt),
                        color = textColor.copy(alpha = 0.6f),
                        fontSize = 10.sp,
                    )
                    if (isOwn) {
                        val tint = when (message.status) {
                            OfflineMessageStatus.READ -> Color(0xFF53BDEB)
                            OfflineMessageStatus.FAILED -> MaterialTheme.colorScheme.error
                            else -> textColor.copy(alpha = 0.6f)
                        }
                        val desc = when (message.status) {
                            OfflineMessageStatus.PENDING -> "Sending"
                            OfflineMessageStatus.SENT -> "Sent"
                            OfflineMessageStatus.DELIVERED -> "Delivered"
                            OfflineMessageStatus.READ -> "Read"
                            OfflineMessageStatus.FAILED -> "Failed"
                        }
                        val icon = when (message.status) {
                            OfflineMessageStatus.PENDING -> Icons.Default.Schedule
                            OfflineMessageStatus.SENT -> Icons.Default.Check
                            OfflineMessageStatus.DELIVERED,
                            OfflineMessageStatus.READ -> Icons.Default.DoneAll
                            OfflineMessageStatus.FAILED -> Icons.Default.ErrorOutline
                        }
                        Icon(
                            imageVector = icon,
                            contentDescription = desc,
                            modifier = Modifier.size(14.dp),
                            tint = tint,
                        )
                        Text(
                            text = message.status.name.lowercase(),
                            color = tint,
                            fontSize = 10.sp,
                        )
                    }
                }

                if (isOwn && message.status == OfflineMessageStatus.FAILED) {
                    TextButton(
                        onClick = onRetry,
                        modifier = Modifier.heightIn(min = 28.dp),
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                    ) {
                        Text("Retry", fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

// ─── Attachment Content ───────────────────────────────────────────────────────

@Composable
internal fun AttachmentContent(
    attachment: AttachmentDto,
    isOwn: Boolean,
) {
    val tint = if (isOwn)
        MaterialTheme.colorScheme.onPrimary
    else
        MaterialTheme.colorScheme.onSurfaceVariant

    Spacer(Modifier.height(4.dp))
    HorizontalDivider(color = tint.copy(alpha = 0.2f))
    Spacer(Modifier.height(4.dp))

    when (val payload = attachment.payload) {
        is AttachmentPayload.Location -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.LocationOn, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                Column {
                    Text(payload.name ?: "📍 Location", color = tint, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text("${payload.latitude}, ${payload.longitude}", color = tint.copy(alpha = 0.7f), fontSize = 11.sp)
                }
            }
        }
        is AttachmentPayload.Contact -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.Person, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                Column {
                    Text(payload.displayName, color = tint, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(payload.phoneNumber, color = tint.copy(alpha = 0.7f), fontSize = 11.sp)
                }
            }
        }
        is AttachmentPayload.Poll -> {
            var hasVoted by remember { mutableStateOf(payload.votes.values.any { it.isNotEmpty() }) }
            var selectedOptions by remember { mutableStateOf(setOf<Int>()) }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.BarChart, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                    Text(payload.question, color = tint, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }

                if (hasVoted) {
                    // Show results
                    payload.options.forEachIndexed { index, option ->
                        val voteCount = payload.votes.values.count { it.contains(index) }
                        val totalVotes = payload.votes.size.coerceAtLeast(1)
                        val percentage = (voteCount * 100) / totalVotes
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            LinearProgressIndicator(
                                progress = { percentage / 100f },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(24.dp),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            )
                            Text("$voteCount", color = tint, fontSize = 11.sp)
                        }
                    }
                } else {
                    // Show vote options
                    payload.options.forEachIndexed { index, option ->
                        OutlinedButton(
                            onClick = {
                                if (payload.isMultipleChoice) {
                                    selectedOptions = if (selectedOptions.contains(index))
                                        selectedOptions - index
                                    else
                                        selectedOptions + index
                                } else {
                                    selectedOptions = setOf(index)
                                    hasVoted = true
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = if (selectedOptions.contains(index))
                                ButtonDefaults.outlinedButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                                )
                            else
                                ButtonDefaults.outlinedButtonColors(),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(option, fontSize = 12.sp)
                        }
                    }

                    if (payload.isMultipleChoice && selectedOptions.isNotEmpty()) {
                        TextButton(onClick = { hasVoted = true }) {
                            Text("Vote", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

// ─── Helpers ──────────────────────────────────────────────────────────────────

internal fun formatShortTime(isoTimestamp: String): String {
    return try {
        val parts = isoTimestamp.split("T")
        if (parts.size >= 2) parts[1].take(5) else isoTimestamp
    } catch (_: Exception) { "" }
}

internal fun formatShortTime(epochMillis: Long): String {
    val totalMinutes = (epochMillis / 60_000).mod(24 * 60)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return hours.toString().padStart(2, '0') + ":" + minutes.toString().padStart(2, '0')
}

// ─── Previews ─────────────────────────────────────────────────────────────────

@Preview
@Composable
private fun MessageBubbleOwnPreview() {
    val msg = OfflineMessage(
        id = "msg-1",
        conversationId = "conv-1",
        senderId = "+1111111111",
        body = "Hey! Are you coming tonight?",
        createdAt = 1_782_650_000_000,
        serverSeq = 1,
        status = OfflineMessageStatus.SENT,
    )
    org.sankar.chatnow.theme.AppTheme(themeMode = org.sankar.chatnow.theme.ThemeMode.LIGHT) {
        MessageBubble(message = msg, isOwn = true, onRetry = {})
    }
}

@Preview
@Composable
private fun MessageBubbleOtherPreview() {
    val msg = OfflineMessage(
        id = "msg-2",
        conversationId = "conv-1",
        senderId = "+2222222222",
        body = "Yes, see you at the park!",
        createdAt = 1_782_650_060_000,
        serverSeq = 2,
        status = OfflineMessageStatus.DELIVERED,
    )
    org.sankar.chatnow.theme.AppTheme(themeMode = org.sankar.chatnow.theme.ThemeMode.LIGHT) {
        MessageBubble(message = msg, isOwn = false, onRetry = {})
    }
}
