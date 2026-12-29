package com.nonet.messenger.ui.screens.nearby

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nonet.messenger.domain.model.BluetoothHardwareState
import com.nonet.messenger.domain.model.ConnectionStatus
import com.nonet.messenger.domain.model.DiscoveredDevice
import com.nonet.messenger.ui.components.AvatarBadge
import com.nonet.messenger.ui.components.NoNetCard
import com.nonet.messenger.ui.components.StatusPill
import com.nonet.messenger.ui.theme.NoNetColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun NearbyScreen(
    hardwareState: BluetoothHardwareState,
    isScanning: Boolean,
    isAdvertising: Boolean,
    discoveredDevices: List<DiscoveredDevice>,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onRefresh: () -> Unit,
    onRequestPermissions: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onConnect: (bluetoothAddress: String) -> Unit,
    onOpenChat: (peerId: String) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(NoNetColors.Background)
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
                Text(
                    text = "Nearby",
                    style = MaterialTheme.typography.headlineSmall,
                    color = NoNetColors.PrimaryText
                )

                IconButton(
                    onClick = onRefresh,
                    enabled = hardwareState == BluetoothHardwareState.READY
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh",
                        tint = if (hardwareState == BluetoothHardwareState.READY) {
                            NoNetColors.PrimaryText
                        } else {
                            NoNetColors.MutedText
                        }
                    )
                }
            }
        }

        // Bluetooth / Permission warning
        if (hardwareState != BluetoothHardwareState.READY) {
            item {
                BluetoothActionCard(
                    hardwareState = hardwareState,
                    onRequestPermissions = onRequestPermissions,
                    onEnableBluetooth = onEnableBluetooth
                )
            }
        }

        // Radar Card (primary visual moment)
        item {
            NoNetCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            label = when {
                                hardwareState != BluetoothHardwareState.READY -> "Bluetooth off"
                                isScanning -> "Scanning"
                                else -> "Idle"
                            },
                            color = when {
                                hardwareState != BluetoothHardwareState.READY -> NoNetColors.Error
                                isScanning -> NoNetColors.PrimaryAccent
                                else -> NoNetColors.SecondaryText
                            }
                        )

                        StatusPill(
                            label = if (isAdvertising) "Visible" else "Hidden",
                            color = if (isAdvertising) NoNetColors.SecondaryAccent else NoNetColors.MutedText
                        )
                    }

                    LiveBleRadar(
                        isScanning = isScanning && hardwareState == BluetoothHardwareState.READY,
                        devices = discoveredDevices,
                        modifier = Modifier.size(220.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = if (isScanning) onStopScan else onStartScan,
                            enabled = hardwareState == BluetoothHardwareState.READY,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isScanning) NoNetColors.CardElevated else NoNetColors.PrimaryAccent,
                                contentColor = if (isScanning) NoNetColors.PrimaryText else NoNetColors.Background,
                                disabledContainerColor = NoNetColors.SecondaryBackground,
                                disabledContentColor = NoNetColors.MutedText
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                        ) {
                            Text(
                                text = if (isScanning) "Stop scanning" else "Start scanning",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        OutlinedButton(
                            onClick = onRefresh,
                            enabled = hardwareState == BluetoothHardwareState.READY,
                            border = BorderStroke(1.dp, NoNetColors.BorderSubtle),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.height(46.dp)
                        ) {
                            Text(
                                text = "Refresh",
                                style = MaterialTheme.typography.labelLarge,
                                color = NoNetColors.PrimaryText
                            )
                        }
                    }
                }
            }
        }

        // Device List Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Devices",
                    style = MaterialTheme.typography.titleSmall,
                    color = NoNetColors.SecondaryText
                )
                Text(
                    text = "${discoveredDevices.size} found",
                    style = MaterialTheme.typography.bodySmall,
                    color = NoNetColors.MutedText
                )
            }
        }

        if (discoveredDevices.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (isScanning) "Searching nearby..." else "No devices found",
                        style = MaterialTheme.typography.titleSmall,
                        color = NoNetColors.PrimaryText
                    )
                    Text(
                        text = "Open NoNet on another phone nearby with Bluetooth on",
                        style = MaterialTheme.typography.bodySmall,
                        color = NoNetColors.SecondaryText
                    )
                }
            }
        } else {
            items(discoveredDevices, key = { it.bluetoothAddress }) { device ->
                AnimatedVisibility(visible = true, enter = fadeIn()) {
                    DiscoveredDeviceCard(
                        device = device,
                        onConnect = { onConnect(device.bluetoothAddress) },
                        onOpenChat = { onOpenChat(device.deviceId) }
                    )
                }
            }
        }
    }
}

@Composable
private fun BluetoothActionCard(
    hardwareState: BluetoothHardwareState,
    onRequestPermissions: () -> Unit,
    onEnableBluetooth: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = NoNetColors.ErrorSoft,
        border = BorderStroke(1.dp, NoNetColors.Error.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = if (hardwareState == BluetoothHardwareState.MISSING_PERMISSIONS) {
                    Icons.Rounded.Security
                } else {
                    Icons.Rounded.BluetoothDisabled
                },
                contentDescription = null,
                tint = NoNetColors.Error,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when (hardwareState) {
                        BluetoothHardwareState.DISABLED -> "Bluetooth is off"
                        BluetoothHardwareState.MISSING_PERMISSIONS -> "Bluetooth permission needed"
                        BluetoothHardwareState.UNSUPPORTED -> "BLE not supported"
                        BluetoothHardwareState.READY -> ""
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = NoNetColors.PrimaryText
                )
            }
            if (hardwareState != BluetoothHardwareState.UNSUPPORTED) {
                Button(
                    onClick = {
                        if (hardwareState == BluetoothHardwareState.MISSING_PERMISSIONS) {
                            onRequestPermissions()
                        } else {
                            onEnableBluetooth()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NoNetColors.PrimaryAccent,
                        contentColor = NoNetColors.Background
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (hardwareState == BluetoothHardwareState.MISSING_PERMISSIONS) "Allow" else "Enable",
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveBleRadar(
    isScanning: Boolean,
    devices: List<DiscoveredDevice>,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "radar")
    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sweep"
    )

    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val maxR = size.minDimension * 0.46f

        listOf(0.33f, 0.66f, 1.0f).forEach { fraction ->
            drawCircle(
                color = NoNetColors.BorderSubtle,
                radius = maxR * fraction,
                center = center,
                style = Stroke(width = 1.2f)
            )
        }

        if (isScanning) {
            rotate(degrees = sweepAngle, pivot = center) {
                drawCircle(
                    brush = Brush.sweepGradient(
                        0.0f to Color.Transparent,
                        0.82f to Color.Transparent,
                        0.97f to NoNetColors.PrimaryAccent.copy(alpha = 0.14f),
                        1.0f to NoNetColors.PrimaryAccent.copy(alpha = 0.36f),
                        center = center
                    ),
                    radius = maxR,
                    center = center
                )
            }
        }

        drawCircle(color = NoNetColors.PrimaryAccent, radius = 6f, center = center)

        devices.forEach { device ->
            val angleRad = (abs(device.bluetoothAddress.hashCode()) % 360) * (PI / 180.0)
            val normalizedDist = (1f - (device.signalQualityPercent / 100f)).coerceIn(0.24f, 0.90f)
            val r = maxR * normalizedDist
            val pos = Offset(
                x = center.x + (cos(angleRad) * r).toFloat(),
                y = center.y + (sin(angleRad) * r).toFloat()
            )
            val dotColor = when (device.connectionStatus) {
                ConnectionStatus.CONNECTED, ConnectionStatus.RELAYING -> NoNetColors.PrimaryAccent
                else -> NoNetColors.SecondaryAccent
            }
            drawCircle(color = dotColor.copy(alpha = 0.22f), radius = 14f, center = pos)
            drawCircle(color = dotColor, radius = 6f, center = pos)
        }
    }
}

@Composable
private fun DiscoveredDeviceCard(
    device: DiscoveredDevice,
    onConnect: () -> Unit,
    onOpenChat: () -> Unit
) {
    val isConnected = device.connectionStatus == ConnectionStatus.CONNECTED ||
        device.connectionStatus == ConnectionStatus.RELAYING
    val isConnecting = device.connectionStatus == ConnectionStatus.CONNECTING

    NoNetCard(
        modifier = Modifier.fillMaxWidth(),
        highlighted = isConnected
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AvatarBadge(
                initials = device.deviceName.take(2),
                size = 42.dp,
                isOnline = isConnected
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = device.deviceName,
                    style = MaterialTheme.typography.titleSmall,
                    color = NoNetColors.PrimaryText
                )
                Text(
                    text = "${device.deviceId.take(8).uppercase()} · ${device.rssi} dBm",
                    style = MaterialTheme.typography.labelSmall,
                    color = NoNetColors.SecondaryText
                )
            }

            if (isConnected) {
                Button(
                    onClick = onOpenChat,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NoNetColors.PrimaryAccent,
                        contentColor = NoNetColors.Background
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text("Chat", style = MaterialTheme.typography.labelLarge)
                }
            } else {
                OutlinedButton(
                    onClick = onConnect,
                    enabled = !isConnecting,
                    border = BorderStroke(1.dp, NoNetColors.BorderActive),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (isConnecting) "Connecting" else "Connect",
                        style = MaterialTheme.typography.labelLarge,
                        color = NoNetColors.PrimaryAccent
                    )
                }
            }
        }
    }
}
