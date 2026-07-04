package org.sankar.chatnow.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.sankar.chatnow.contacts.ContactItem

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactPickerScreen(
    contacts: List<ContactItem>,
    onContactClick: (ContactItem) -> Unit,
    onInviteClick: (ContactItem) -> Unit,
    onBackClick: () -> Unit,
    onSearchQuery: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var searchText by remember { mutableStateOf("") }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("New Chat", fontWeight = FontWeight.Bold) },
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
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // Search bar
            OutlinedTextField(
                value = searchText,
                onValueChange = {
                    searchText = it
                    onSearchQuery(it)
                },
                placeholder = { Text("Search by name or phone number") },
                leadingIcon = {
                    Icon(Icons.Default.Search, contentDescription = "Search")
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = MaterialTheme.shapes.medium,
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                ),
            )

            if (contacts.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        )
                        Text(
                            "No contacts found",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 16.sp,
                        )
                        Text(
                            "Search by name or phone number to find users",
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            fontSize = 13.sp,
                        )
                    }
                }
            } else {
                val onChatNow = contacts.filter { it.isRegistered }
                val invite = contacts.filter { !it.isRegistered }

                LazyColumn(
                    contentPadding = PaddingValues(vertical = 4.dp),
                ) {
                    if (onChatNow.isNotEmpty()) {
                        item(key = "header_on_chatnow") {
                            SectionHeader(title = "On ChatNow")
                        }
                        items(onChatNow, key = { "registered_${it.phoneNumber}" }) { contact ->
                            ContactRow(
                                contact = contact,
                                isRegistered = true,
                                onClick = { onContactClick(contact) },
                            )
                        }
                    }

                    if (invite.isNotEmpty()) {
                        item(key = "header_invite") {
                            SectionHeader(title = "Invite")
                        }
                        items(invite, key = { "invite_${it.phoneNumber}" }) { contact ->
                            ContactRow(
                                contact = contact,
                                isRegistered = false,
                                onClick = { onInviteClick(contact) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth(),
    )
}

@Composable
private fun ContactRow(
    contact: ContactItem,
    isRegistered: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier.size(48.dp),
            shape = CircleShape,
            color = if (isRegistered) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = contact.displayName.take(1).uppercase(),
                    fontWeight = FontWeight.Bold,
                    color = if (isRegistered) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.width(16.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = contact.displayName,
                fontWeight = FontWeight.Medium,
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = contact.phoneNumber,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (isRegistered) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = "On ChatNow",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        } else {
            Text(
                text = "Invite",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }

    HorizontalDivider(
        modifier = Modifier.padding(start = 72.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
    )
}

// ─── Previews ─────────────────────────────────────────────────────────────────

@Preview
@Composable
private fun ContactPickerScreenEmptyPreview() {
    org.sankar.chatnow.theme.AppTheme(themeMode = org.sankar.chatnow.theme.ThemeMode.LIGHT) {
        ContactPickerScreen(
            contacts = emptyList(),
            onContactClick = {},
            onInviteClick = {},
            onBackClick = {},
            onSearchQuery = {},
        )
    }
}

@Preview
@Composable
private fun ContactPickerScreenPopulatedPreview() {
    val sampleContacts = listOf(
        ContactItem(phoneNumber = "+1234567890", displayName = "Alice", isRegistered = true),
        ContactItem(phoneNumber = "+0987654321", displayName = "Bob", isRegistered = true),
        ContactItem(phoneNumber = "+5551234567", displayName = "Charlie", isRegistered = false),
        ContactItem(phoneNumber = "+7775553333", displayName = "Diana", isRegistered = false),
    )
    org.sankar.chatnow.theme.AppTheme(themeMode = org.sankar.chatnow.theme.ThemeMode.LIGHT) {
        ContactPickerScreen(
            contacts = sampleContacts,
            onContactClick = {},
            onInviteClick = {},
            onBackClick = {},
            onSearchQuery = {},
        )
    }
}
