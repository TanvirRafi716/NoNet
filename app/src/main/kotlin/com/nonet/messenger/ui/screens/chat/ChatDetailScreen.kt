package com.nonet.messenger.ui.screens.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nonet.messenger.domain.model.ChatMessage
import com.nonet.messenger.domain.model.ConnectionStatus
import com.nonet.messenger.domain.model.DeliveryRoute
import com.nonet.messenger.domain.model.DeliveryStatus
import com.nonet.messenger.domain.model.Peer
import com.nonet.messenger.ui.components.AvatarBadge
import com.nonet.messenger.ui.theme.NoNetColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val quickEmojis = listOf("👋", "👍", "✅", "📍", "⚡", "🔒", "🙏", "🔥", "😄", "🤝")

@Composable
fun ChatDetailScreen(
    peer: Peer?,
    peerId: String,
    messages: List<ChatMessage>,
    activeConnectionsCount: Int,
    onBack: () -> Unit,
    onSendMessage: (String) -> Unit,
    onRetryMessage: (messageId: String) -> Unit,
    onBlockPeer: () -> Unit
) {
    var inputText by rememberSaveable { mutableStateOf("") }
    var showEmojiBar by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val isDirectlyConnected = peer?.connectionStatus == ConnectionStatus.CONNECTED ||
        peer?.connectionStatus == ConnectionStatus.RELAYING
    val canRelay = !isDirectlyConnected && activeConnectionsCount > 0

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NoNetColors.Background)
            .statusBarsPadding()
    ) {
        // Clean Top Bar
        Surface(
            color = NoNetColors.SecondaryBackground,
            border = BorderStroke(0.5.dp, NoNetColors.BorderSubtle)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = NoNetColors.PrimaryText
                    )
                }

                AvatarBadge(
                    initials = (peer?.username ?: peerId).take(2),
                    size = 38.dp,
                    isOnline = isDirectlyConnected
                )

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = peer?.username ?: "Node ${peerId.take(6).uppercase()}",
                        style = MaterialTheme.typography.titleMedium,
                        color = NoNetColors.PrimaryText
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "Encrypted",
                            tint = if (isDirectlyConnected) NoNetColors.PrimaryAccent else NoNetColors.SecondaryText,
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = when {
                                isDirectlyConnected -> "Direct"
                                canRelay -> "Relay available"
                                else -> "Offline"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isDirectlyConnected) NoNetColors.PrimaryAccent else NoNetColors.SecondaryText
                        )
                    }
                }

                IconButton(onClick = onBlockPeer) {
                    Icon(
                        imageVector = Icons.Rounded.Block,
                        contentDescription = "Block",
                        tint = NoNetColors.SecondaryText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Messages
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (messages.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "End-to-end encrypted",
                            style = MaterialTheme.typography.bodySmall,
                            color = NoNetColors.MutedText
                        )
                    }
                }
            } else {
                items(messages, key = { it.messageId }) { msg ->
                    MessageBubble(
                        message = msg,
                        onRetry = { onRetryMessage(msg.messageId) }
                    )
                }
            }
        }

        // Quick Emoji Strip
        AnimatedVisibility(visible = showEmojiBar) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NoNetColors.SecondaryBackground)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(quickEmojis) { emoji ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = NoNetColors.CardBackground,
                        modifier = Modifier.clickable { inputText += emoji }
                    ) {
                        Text(
                            text = emoji,
                            fontSize = 20.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // Composer
        Surface(
            color = NoNetColors.SecondaryBackground,
            border = BorderStroke(0.5.dp, NoNetColors.BorderSubtle)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(onClick = { showEmojiBar = !showEmojiBar }) {
                    Icon(
                        imageVector = Icons.Rounded.EmojiEmotions,
                        contentDescription = "Emoji",
                        tint = if (showEmojiBar) NoNetColors.PrimaryAccent else NoNetColors.SecondaryText
                    )
                }

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(
                            "Message",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NoNetColors.SecondaryText
                        )
                    },
                    maxLines = 4,
                    shape = RoundedCornerShape(18.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = NoNetColors.CardBackground,
                        unfocusedContainerColor = NoNetColors.CardBackground,
                        focusedBorderColor = NoNetColors.BorderActive,
                        unfocusedBorderColor = NoNetColors.BorderSubtle,
                        focusedTextColor = NoNetColors.PrimaryText,
                        unfocusedTextColor = NoNetColors.PrimaryText,
                        cursorColor = NoNetColors.PrimaryAccent
                    )
                )

                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            if (inputText.isNotBlank()) NoNetColors.PrimaryAccent else NoNetColors.CardElevated
                        )
                        .clickable(enabled = inputText.isNotBlank()) {
                            onSendMessage(inputText)
                            inputText = ""
                            showEmojiBar = false
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Send",
                        tint = if (inputText.isNotBlank()) NoNetColors.Background else NoNetColors.MutedText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(
    message: ChatMessage,
    onRetry: () -> Unit
) {
    val isOutgoing = message.isOutgoing
    val bubbleBg = if (isOutgoing) NoNetColors.CardElevated else NoNetColors.CardBackground
    val bubbleBorder = when {
        message.deliveryStatus == DeliveryStatus.FAILED -> NoNetColors.Error.copy(alpha = 0.55f)
        isOutgoing -> NoNetColors.BorderActive
        else -> NoNetColors.BorderSubtle
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isOutgoing) Alignment.End else Alignment.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isOutgoing) 16.dp else 4.dp,
                bottomEnd = if (isOutgoing) 4.dp else 16.dp
            ),
            color = bubbleBg,
            border = BorderStroke(1.dp, bubbleBorder),
            modifier = Modifier.widthIn(max = 290.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = NoNetColors.PrimaryText
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = formatBubbleTime(message.timestamp),
                        style = MaterialTheme.typography.labelSmall,
                        color = NoNetColors.SecondaryText
                    )

                    if (message.deliveryRoute == DeliveryRoute.RELAYED) {
                        Text(
                            text = if (message.hopCount > 0) "Relayed · ${message.hopCount}h" else "Relayed",
                            style = MaterialTheme.typography.labelSmall,
                            color = NoNetColors.SecondaryAccent
                        )
                    }

                    if (isOutgoing) {
                        DeliveryStatusBadge(message.deliveryStatus)
                    }
                }

                if (isOutgoing && message.deliveryStatus == DeliveryStatus.FAILED) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(NoNetColors.ErrorSoft)
                            .clickable { onRetry() }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Retry",
                            tint = NoNetColors.Error,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Retry",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = NoNetColors.Error
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeliveryStatusBadge(status: DeliveryStatus) {
    val (label, icon, tint) = when (status) {
        DeliveryStatus.QUEUED -> Triple("Queued", Icons.Rounded.Schedule, NoNetColors.SecondaryText)
        DeliveryStatus.SENDING -> Triple("Sending", Icons.Rounded.Schedule, NoNetColors.SecondaryAccent)
        DeliveryStatus.SENT_TO_PEER -> Triple("Sent", Icons.Rounded.Done, NoNetColors.SecondaryAccent)
        DeliveryStatus.RELAYED -> Triple("Relayed", Icons.Rounded.Hub, NoNetColors.SecondaryAccent)
        DeliveryStatus.DELIVERED -> Triple("Delivered", Icons.Rounded.DoneAll, NoNetColors.PrimaryAccent)
        DeliveryStatus.FAILED -> Triple("Failed", Icons.Rounded.ErrorOutline, NoNetColors.Error)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint
        )
    }
}

private fun formatBubbleTime(timestamp: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestamp))
