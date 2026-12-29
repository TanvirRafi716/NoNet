package com.nonet.messenger.ui.screens.network

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nonet.messenger.domain.model.ConnectionStatus
import com.nonet.messenger.domain.model.MeshNode
import com.nonet.messenger.domain.model.NetworkStats
import com.nonet.messenger.ui.components.NoNetCard
import com.nonet.messenger.ui.components.StatusPill
import com.nonet.messenger.ui.theme.NoNetColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun NetworkScreen(
    meshNodes: List<MeshNode>,
    networkStats: NetworkStats
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(NoNetColors.Background)
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Network",
                    style = MaterialTheme.typography.headlineSmall,
                    color = NoNetColors.PrimaryText
                )
                StatusPill(
                    label = if (networkStats.activeConnections > 0) "Active" else "Standalone",
                    color = if (networkStats.activeConnections > 0) NoNetColors.PrimaryAccent else NoNetColors.SecondaryText
                )
            }
        }

        // Mesh Graph (primary visual moment)
        item {
            NoNetCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    MeshTopologyCanvas(
                        nodes = meshNodes,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(230.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        LegendItem("Connected", NoNetColors.PrimaryAccent)
                        LegendItem("Nearby", NoNetColors.SecondaryAccent)
                        LegendItem("Relaying", NoNetColors.Warning)
                    }
                }
            }
        }

        // Compact 4-stat bar
        item {
            NoNetCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 14.dp, horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    StatColumn("Links", networkStats.activeConnections, NoNetColors.PrimaryAccent)
                    StatColumn("Forwarded", networkStats.messagesForwarded, NoNetColors.PrimaryText)
                    StatColumn("Delivered", networkStats.messagesDelivered, NoNetColors.PrimaryText)
                    StatColumn("Pending", networkStats.pendingMessages, NoNetColors.SecondaryText)
                }
            }
        }

        // Nodes
        item {
            Text(
                text = "Nodes",
                style = MaterialTheme.typography.titleSmall,
                color = NoNetColors.SecondaryText
            )
        }

        items(meshNodes, key = { it.nodeId }) { node ->
            NoNetCard(
                modifier = Modifier.fillMaxWidth(),
                highlighted = node.status == ConnectionStatus.CONNECTED || node.status == ConnectionStatus.RELAYING
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (node.isSelf) "${node.label} (You)" else node.label,
                            style = MaterialTheme.typography.titleSmall,
                            color = NoNetColors.PrimaryText
                        )
                        Text(
                            text = buildString {
                                append(node.nodeId.take(10).uppercase())
                                node.rssi?.let { append(" · $it dBm") }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = NoNetColors.SecondaryText
                        )
                    }

                    val (label, color) = when (node.status) {
                        ConnectionStatus.CONNECTED -> "Connected" to NoNetColors.PrimaryAccent
                        ConnectionStatus.RELAYING -> "Relaying" to NoNetColors.Warning
                        ConnectionStatus.DISCOVERABLE -> "Discoverable" to NoNetColors.SecondaryAccent
                        ConnectionStatus.CONNECTING -> "Connecting" to NoNetColors.Warning
                        ConnectionStatus.DISCONNECTED -> "Disconnected" to NoNetColors.SecondaryText
                    }
                    StatusPill(label = label, color = color)
                }
            }
        }
    }
}

@Composable
private fun MeshTopologyCanvas(
    nodes: List<MeshNode>,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "mesh_pulse")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "p"
    )

    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val orbitRadius = size.minDimension * 0.36f

        drawCircle(
            color = NoNetColors.BorderSubtle,
            radius = orbitRadius,
            center = center,
            style = Stroke(width = 1.2f)
        )

        val remoteNodes = nodes.filterNot { it.isSelf }
        val positions = HashMap<String, Offset>()
        nodes.firstOrNull { it.isSelf }?.let { positions[it.nodeId] = center }

        remoteNodes.forEachIndexed { idx, node ->
            val angle = (2.0 * PI * idx / remoteNodes.size.coerceAtLeast(1)) - (PI / 2.0)
            val distFactor = if (node.status == ConnectionStatus.CONNECTED || node.status == ConnectionStatus.RELAYING) {
                0.86f
            } else {
                1.08f
            }
            positions[node.nodeId] = Offset(
                x = center.x + (cos(angle) * orbitRadius * distFactor).toFloat(),
                y = center.y + (sin(angle) * orbitRadius * distFactor).toFloat()
            )
        }

        remoteNodes.forEach { node ->
            val target = positions[node.nodeId] ?: return@forEach
            val isLinked = node.status == ConnectionStatus.CONNECTED || node.status == ConnectionStatus.RELAYING
            if (isLinked) {
                val lineColor = if (node.status == ConnectionStatus.RELAYING) NoNetColors.Warning else NoNetColors.PrimaryAccent
                drawLine(
                    color = lineColor.copy(alpha = 0.6f),
                    start = center,
                    end = target,
                    strokeWidth = 2f
                )
                val packetPos = Offset(
                    x = center.x + (target.x - center.x) * pulse,
                    y = center.y + (target.y - center.y) * pulse
                )
                drawCircle(color = lineColor, radius = 3.5f, center = packetPos)
            } else {
                drawLine(
                    color = NoNetColors.SecondaryAccent.copy(alpha = 0.3f),
                    start = center,
                    end = target,
                    strokeWidth = 1.2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                )
            }
        }

        remoteNodes.forEach { node ->
            val pos = positions[node.nodeId] ?: return@forEach
            val color = when (node.status) {
                ConnectionStatus.CONNECTED -> NoNetColors.PrimaryAccent
                ConnectionStatus.RELAYING -> NoNetColors.Warning
                ConnectionStatus.DISCOVERABLE -> NoNetColors.SecondaryAccent
                else -> NoNetColors.SecondaryText
            }
            drawCircle(color = NoNetColors.CardBackground, radius = 10f, center = pos)
            drawCircle(color = color, radius = 5.5f, center = pos)
        }

        drawCircle(color = NoNetColors.CardElevated, radius = 14f, center = center)
        drawCircle(color = NoNetColors.PrimaryAccent, radius = 7f, center = center)
    }
}

@Composable
private fun StatColumn(label: String, value: Int, color: Color) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = color
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = NoNetColors.SecondaryText
        )
    }
}

@Composable
private fun LegendItem(label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Canvas(modifier = Modifier.height(8.dp).padding(end = 2.dp)) {
            drawCircle(color = color, radius = 3.5.dp.toPx(), center = Offset(3.5.dp.toPx(), 4.dp.toPx()))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = NoNetColors.SecondaryText
        )
    }
}
