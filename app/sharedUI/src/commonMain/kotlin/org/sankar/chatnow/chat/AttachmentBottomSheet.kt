package org.sankar.chatnow.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AttachmentBottomSheet(
    onDismiss: () -> Unit,
    onLocationSelected: (AttachmentPayload) -> Unit,
    onContactSelected: (AttachmentPayload) -> Unit,
    onPollSelected: (AttachmentPayload) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Share", fontWeight = FontWeight.Bold, fontSize = 18.sp)

            // Location
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onLocationSelected(AttachmentPayload.Location(latitude = 0.0, longitude = 0.0, name = "Share location")) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(Icons.Default.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Location", fontSize = 16.sp)
            }

            HorizontalDivider()

            // Contact
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onContactSelected(AttachmentPayload.Contact(phoneNumber = "", displayName = "")) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(Icons.Default.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Contact", fontSize = 16.sp)
            }

            HorizontalDivider()

            // Poll
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPollSelected(AttachmentPayload.Poll(question = "", options = listOf("Option 1", "Option 2"))) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(Icons.Default.BarChart, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Poll", fontSize = 16.sp)
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
