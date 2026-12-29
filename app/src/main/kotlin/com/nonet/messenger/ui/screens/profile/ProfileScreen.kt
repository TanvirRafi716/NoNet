package com.nonet.messenger.ui.screens.profile

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nonet.messenger.BuildConfig
import com.nonet.messenger.domain.model.AppSettings
import com.nonet.messenger.domain.model.Peer
import com.nonet.messenger.domain.model.TrustStatus
import com.nonet.messenger.domain.model.UserProfile
import com.nonet.messenger.ui.components.AvatarBadge
import com.nonet.messenger.ui.components.NoNetCard
import com.nonet.messenger.ui.components.QrCodeView
import com.nonet.messenger.ui.theme.NoNetColors

@Composable
fun ProfileScreen(
    localUser: UserProfile?,
    settings: AppSettings,
    peers: List<Peer>,
    onUpdateUsername: (String) -> Unit,
    onToggleVisibility: (Boolean) -> Unit,
    onToggleBackgroundDiscovery: (Boolean) -> Unit,
    onToggleRequireApproval: (Boolean) -> Unit,
    onToggleRelay: (Boolean) -> Unit,
    onUnblockPeer: (String) -> Unit,
    onClearHistory: () -> Unit
) {
    val context = LocalContext.current
    var showEditNameDialog by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showBlockedDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }

    val blockedPeers = peers.filter { it.trustStatus == TrustStatus.BLOCKED }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(NoNetColors.Background)
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                text = "Profile",
                style = MaterialTheme.typography.headlineSmall,
                color = NoNetColors.PrimaryText
            )
        }

        // Identity Card
        item {
            NoNetCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AvatarBadge(
                            initials = localUser?.avatar ?: "NN",
                            size = 52.dp,
                            isOnline = settings.deviceVisible
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = localUser?.username ?: "NoNet Node",
                                style = MaterialTheme.typography.titleMedium,
                                color = NoNetColors.PrimaryText
                            )
                            Text(
                                text = localUser?.shortFingerprint ?: "...",
                                style = MaterialTheme.typography.labelMedium,
                                color = NoNetColors.SecondaryText
                            )
                        }
                        IconButton(onClick = { showEditNameDialog = true }) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Edit name",
                                tint = NoNetColors.SecondaryText,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { showQrDialog = true },
                        border = BorderStroke(1.dp, NoNetColors.BorderSubtle),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QrCode2,
                            contentDescription = null,
                            tint = NoNetColors.PrimaryAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = "Share QR code",
                            color = NoNetColors.PrimaryText,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }

        // Bluetooth
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Bluetooth", style = MaterialTheme.typography.titleSmall, color = NoNetColors.SecondaryText)
                NoNetCard(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        SettingToggleRow(
                            title = "Device visibility",
                            subtitle = "Stay discoverable nearby",
                            checked = settings.deviceVisible,
                            onCheckedChange = onToggleVisibility
                        )
                        HorizontalDivider(color = NoNetColors.BorderSubtle)
                        SettingToggleRow(
                            title = "Background discovery",
                            subtitle = "Keep scanning in background",
                            checked = settings.backgroundDiscoveryEnabled,
                            onCheckedChange = onToggleBackgroundDiscovery
                        )
                        HorizontalDivider(color = NoNetColors.BorderSubtle)
                        SettingToggleRow(
                            title = "Mesh relay",
                            subtitle = "Forward encrypted packets for peers",
                            checked = settings.relayEnabled,
                            onCheckedChange = onToggleRelay
                        )
                    }
                }
            }
        }

        // Privacy
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Privacy", style = MaterialTheme.typography.titleSmall, color = NoNetColors.SecondaryText)
                NoNetCard(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        SettingToggleRow(
                            title = "Require approval",
                            subtitle = "Confirm new connections",
                            checked = settings.requireConnectionApproval,
                            onCheckedChange = onToggleRequireApproval
                        )
                        HorizontalDivider(color = NoNetColors.BorderSubtle)
                        SettingActionRow(
                            icon = Icons.Rounded.Block,
                            title = "Blocked devices",
                            subtitle = "${blockedPeers.size} blocked",
                            onClick = { showBlockedDialog = true }
                        )
                        HorizontalDivider(color = NoNetColors.BorderSubtle)
                        SettingActionRow(
                            icon = Icons.Rounded.BatteryAlert,
                            title = "Battery optimization",
                            subtitle = "System background settings",
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }

        // Data
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Data", style = MaterialTheme.typography.titleSmall, color = NoNetColors.SecondaryText)
                NoNetCard(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        SettingActionRow(
                            icon = Icons.Rounded.DeleteOutline,
                            title = "Clear chat history",
                            subtitle = "Delete all local messages",
                            tint = NoNetColors.Error,
                            onClick = { showClearConfirm = true }
                        )
                        HorizontalDivider(color = NoNetColors.BorderSubtle)
                        SettingActionRow(
                            icon = Icons.Rounded.Info,
                            title = "About NoNet",
                            subtitle = "Version ${BuildConfig.VERSION_NAME}",
                            onClick = { showAboutDialog = true }
                        )
                    }
                }
            }
        }
    }

    if (showEditNameDialog) {
        var draft by remember { mutableStateOf(localUser?.username.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showEditNameDialog = false },
            containerColor = NoNetColors.CardBackground,
            title = { Text("Display name", color = NoNetColors.PrimaryText) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.take(24) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NoNetColors.PrimaryAccent,
                        unfocusedBorderColor = NoNetColors.BorderSubtle,
                        focusedTextColor = NoNetColors.PrimaryText,
                        unfocusedTextColor = NoNetColors.PrimaryText
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateUsername(draft)
                        showEditNameDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NoNetColors.PrimaryAccent,
                        contentColor = NoNetColors.Background
                    )
                ) { Text("Save") }
            },
            dismissButton = {
                OutlinedButton(onClick = { showEditNameDialog = false }) {
                    Text("Cancel", color = NoNetColors.SecondaryText)
                }
            }
        )
    }

    if (showQrDialog && localUser != null) {
        val qrPayload = "nonet://peer?id=${localUser.id}&name=${localUser.username}&pk=${localUser.publicKey}"
        AlertDialog(
            onDismissRequest = { showQrDialog = false },
            containerColor = NoNetColors.CardBackground,
            title = { Text("Identity QR", color = NoNetColors.PrimaryText) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    QrCodeView(payload = qrPayload, size = 200.dp)
                    Text(
                        text = localUser.shortFingerprint,
                        style = MaterialTheme.typography.labelMedium,
                        color = NoNetColors.PrimaryAccent
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { showQrDialog = false },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NoNetColors.PrimaryAccent,
                        contentColor = NoNetColors.Background
                    )
                ) { Text("Done") }
            }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = NoNetColors.CardBackground,
            title = { Text("Clear chat history?", color = NoNetColors.PrimaryText) },
            text = {
                Text("This permanently deletes all local conversations.", color = NoNetColors.SecondaryText)
            },
            confirmButton = {
                Button(
                    onClick = {
                        onClearHistory()
                        showClearConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NoNetColors.Error,
                        contentColor = NoNetColors.Background
                    )
                ) { Text("Clear") }
            },
            dismissButton = {
                OutlinedButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel", color = NoNetColors.SecondaryText)
                }
            }
        )
    }

    if (showBlockedDialog) {
        AlertDialog(
            onDismissRequest = { showBlockedDialog = false },
            containerColor = NoNetColors.CardBackground,
            title = { Text("Blocked devices", color = NoNetColors.PrimaryText) },
            text = {
                if (blockedPeers.isEmpty()) {
                    Text("No blocked devices", color = NoNetColors.SecondaryText)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        blockedPeers.forEach { peer ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(peer.username, color = NoNetColors.PrimaryText, style = MaterialTheme.typography.bodyMedium)
                                OutlinedButton(onClick = { onUnblockPeer(peer.peerId) }) {
                                    Text("Unblock", color = NoNetColors.PrimaryAccent)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showBlockedDialog = false },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NoNetColors.PrimaryAccent,
                        contentColor = NoNetColors.Background
                    )
                ) { Text("Close") }
            }
        )
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            containerColor = NoNetColors.CardBackground,
            title = { Text("NoNet", color = NoNetColors.PrimaryText) },
            text = {
                Text(
                    "Offline Bluetooth LE messenger with end-to-end encryption and multi-hop relay. Typical Bluetooth range is 10–30 meters indoors.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NoNetColors.SecondaryText
                )
            },
            confirmButton = {
                Button(
                    onClick = { showAboutDialog = false },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NoNetColors.PrimaryAccent,
                        contentColor = NoNetColors.Background
                    )
                ) { Text("Close") }
            }
        )
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = NoNetColors.PrimaryText)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = NoNetColors.SecondaryText)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = NoNetColors.Background,
                checkedTrackColor = NoNetColors.PrimaryAccent,
                uncheckedThumbColor = NoNetColors.SecondaryText,
                uncheckedTrackColor = NoNetColors.SecondaryBackground,
                uncheckedBorderColor = NoNetColors.BorderSubtle
            )
        )
    }
}

@Composable
private fun SettingActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: Color = NoNetColors.PrimaryText,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = tint)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = NoNetColors.SecondaryText)
        }
    }
}
