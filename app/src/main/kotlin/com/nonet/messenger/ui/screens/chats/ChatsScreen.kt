package com.nonet.messenger.ui.screens.chats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nonet.messenger.domain.model.BluetoothHardwareState
import com.nonet.messenger.domain.model.ConnectionStatus
import com.nonet.messenger.domain.model.ConversationSummary
import com.nonet.messenger.domain.model.DeliveryStatus
import com.nonet.messenger.domain.model.NetworkStats
import com.nonet.messenger.domain.model.Peer
import com.nonet.messenger.domain.model.TrustStatus
import com.nonet.messenger.domain.model.UserProfile
import com.nonet.messenger.ui.components.AvatarBadge
import com.nonet.messenger.ui.components.NoNetCard
import com.nonet.messenger.ui.components.NoNetLogoMark
import com.nonet.messenger.ui.components.StatusPill
import com.nonet.messenger.ui.theme.NoNetColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ChatsScreen(
    localUser: UserProfile?,
    hardwareState: BluetoothHardwareState,
    conversations: List<ConversationSummary>,
    peers: List<Peer>,
    networkStats: NetworkStats,
    onOpenChat: (peerId: String) -> Unit,
    onOpenNearby: () -> Unit,
    onOpenProfile: () -> Unit
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }

    val onlineNearbyPeers = peers.filter {
        it.trustStatus == TrustStatus.TRUSTED &&
            (it.connectionStatus == ConnectionStatus.CONNECTED || it.connectionStatus == ConnectionStatus.DISCOVERABLE)
    }

    val filteredConversations = conversations.filter { conv ->
        searchQuery.isBlank() ||
            conv.participantName.contains(searchQuery, ignoreCase = true) ||
            conv.lastMessage.contains(searchQuery, ignoreCase = true)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NoNetColors.Background)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        NoNetLogoMark(size = 28.dp, animated = false)
                        Text(
                            text = "Chats",
                            style = MaterialTheme.typography.headlineSmall,
                            color = NoNetColors.PrimaryText
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val (statusText, statusColor) = when {
                            hardwareState != BluetoothHardwareState.READY -> "Bluetooth off" to NoNetColors.Error
                            networkStats.activeConnections > 0 -> "${networkStats.activeConnections} connected" to NoNetColors.PrimaryAccent
                            else -> "Offline ready" to NoNetColors.SecondaryAccent
                        }
                        StatusPill(label = statusText, color = statusColor)
                        AvatarBadge(
                            initials = localUser?.avatar ?: "NN",
                            size = 36.dp,
                            isOnline = hardwareState == BluetoothHardwareState.READY,
                            modifier = Modifier.clickable { onOpenProfile() }
                        )
                    }
                }
            }

            // Search
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(
                            "Search",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NoNetColors.SecondaryText
                        )
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Rounded.Search,
                            contentDescription = "Search",
                            tint = NoNetColors.SecondaryText,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = NoNetColors.SecondaryBackground,
                        unfocusedContainerColor = NoNetColors.SecondaryBackground,
                        focusedBorderColor = NoNetColors.BorderActive,
                        unfocusedBorderColor = NoNetColors.BorderSubtle,
                        focusedTextColor = NoNetColors.PrimaryText,
                        unfocusedTextColor = NoNetColors.PrimaryText,
                        cursorColor = NoNetColors.PrimaryAccent
                    )
                )
            }

            // Queued messages notice (only when > 0)
            if (networkStats.pendingMessages > 0) {
                item {
                    NoNetCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = NoNetColors.PrimaryAccent,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "${networkStats.pendingMessages} message${if (networkStats.pendingMessages == 1) "" else "s"} queued",
                                style = MaterialTheme.typography.bodyMedium,
                                color = NoNetColors.PrimaryText
                            )
                        }
                    }
                }
            }

            // Online nearby peers strip
            if (onlineNearbyPeers.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Nearby",
                            style = MaterialTheme.typography.titleSmall,
                            color = NoNetColors.SecondaryText
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(onlineNearbyPeers, key = { it.peerId }) { peer ->
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .width(64.dp)
                                        .clickable { onOpenChat(peer.peerId) }
                                ) {
                                    AvatarBadge(
                                        initials = peer.username.take(2),
                                        size = 48.dp,
                                        isOnline = peer.connectionStatus == ConnectionStatus.CONNECTED
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = peer.username,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = NoNetColors.PrimaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Conversations or clean empty state
            if (filteredConversations.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 56.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = if (searchQuery.isBlank()) "No conversations" else "No results",
                            style = MaterialTheme.typography.titleMedium,
                            color = NoNetColors.PrimaryText
                        )
                        if (searchQuery.isBlank()) {
                            Text(
                                text = "Find a nearby device to start chatting",
                                style = MaterialTheme.typography.bodySmall,
                                color = NoNetColors.SecondaryText
                            )
                            Spacer(Modifier.height(4.dp))
                            Button(
                                onClick = onOpenNearby,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = NoNetColors.PrimaryAccent,
                                    contentColor = NoNetColors.Background
                                ),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Scan nearby", fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            } else {
                items(filteredConversations, key = { it.conversationId }) { conv ->
                    ConversationRow(
                        conversation = conv,
                        onClick = { onOpenChat(conv.participantId) }
                    )
                }
            }
        }

        FloatingActionButton(
            onClick = onOpenNearby,
            containerColor = NoNetColors.PrimaryAccent,
            contentColor = NoNetColors.Background,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 104.dp)
        ) {
            Icon(imageVector = Icons.Rounded.Add, contentDescription = "New chat")
        }
    }
}

@Composable
private fun ConversationRow(
    conversation: ConversationSummary,
    onClick: () -> Unit
) {
    NoNetCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        highlighted = conversation.isPeerConnected
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AvatarBadge(
                initials = conversation.participantAvatar,
                size = 44.dp,
                isOnline = conversation.isPeerConnected
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = conversation.participantName,
                        style = MaterialTheme.typography.titleMedium,
                        color = NoNetColors.PrimaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = formatChatTimestamp(conversation.updatedAt),
                        style = MaterialTheme.typography.bodySmall,
                        color = NoNetColors.SecondaryText
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        conversation.lastDeliveryStatus?.let { DeliveryMiniIcon(it) }
                        Text(
                            text = conversation.lastMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = NoNetColors.SecondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (conversation.unreadCount > 0) {
                        Box(
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .clip(CircleShape)
                                .background(NoNetColors.PrimaryAccent)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = conversation.unreadCount.toString(),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = NoNetColors.Background
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeliveryMiniIcon(status: DeliveryStatus) {
    val (icon, tint) = when (status) {
        DeliveryStatus.QUEUED -> Icons.Rounded.Schedule to NoNetColors.SecondaryText
        DeliveryStatus.SENDING -> Icons.Rounded.Schedule to NoNetColors.SecondaryAccent
        DeliveryStatus.SENT_TO_PEER -> Icons.Rounded.Done to NoNetColors.SecondaryAccent
        DeliveryStatus.RELAYED -> Icons.Rounded.Hub to NoNetColors.SecondaryAccent
        DeliveryStatus.DELIVERED -> Icons.Rounded.DoneAll to NoNetColors.PrimaryAccent
        DeliveryStatus.FAILED -> Icons.Rounded.ErrorOutline to NoNetColors.Error
    }
    Icon(
        imageVector = icon,
        contentDescription = status.name,
        tint = tint,
        modifier = Modifier.size(14.dp)
    )
}

private fun formatChatTimestamp(timestamp: Long): String {
    if (timestamp <= 0L) return ""
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestamp))
}
