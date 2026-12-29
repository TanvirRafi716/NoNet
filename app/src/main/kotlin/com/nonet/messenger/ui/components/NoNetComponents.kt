package com.nonet.messenger.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.nonet.messenger.domain.model.PendingConnectionRequest
import com.nonet.messenger.ui.theme.NoNetColors

/**
 * Geometric NoNet wireless emblem.
 */
@Composable
fun NoNetLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    animated: Boolean = false
) {
    val alphaOuter = if (animated) {
        val transition = rememberInfiniteTransition(label = "logo_pulse")
        val pulse by transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pulse"
        )
        pulse * 0.85f
    } else {
        0.75f
    }

    Canvas(modifier = modifier.size(size)) {
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val strokeWidth = this.size.minDimension * 0.068f

        val outerRadius = this.size.minDimension * 0.42f
        val outerTopLeft = Offset(center.x - outerRadius, center.y - outerRadius)
        val outerSize = Size(outerRadius * 2f, outerRadius * 2f)

        drawArc(
            color = NoNetColors.PrimaryAccent.copy(alpha = alphaOuter),
            startAngle = -55f,
            sweepAngle = 110f,
            useCenter = false,
            topLeft = outerTopLeft,
            size = outerSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        )
        drawArc(
            color = NoNetColors.PrimaryAccent.copy(alpha = alphaOuter),
            startAngle = 125f,
            sweepAngle = 110f,
            useCenter = false,
            topLeft = outerTopLeft,
            size = outerSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        )

        val innerRadius = this.size.minDimension * 0.27f
        val innerTopLeft = Offset(center.x - innerRadius, center.y - innerRadius)
        val innerSize = Size(innerRadius * 2f, innerRadius * 2f)
        drawArc(
            color = NoNetColors.SecondaryAccent,
            startAngle = -45f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = innerTopLeft,
            size = innerSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        )
        drawArc(
            color = NoNetColors.SecondaryAccent,
            startAngle = 135f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = innerTopLeft,
            size = innerSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        )

        drawCircle(
            color = NoNetColors.PrimaryAccent,
            radius = this.size.minDimension * 0.11f,
            center = center
        )
    }
}

@Composable
fun AvatarBadge(
    initials: String,
    size: Dp = 44.dp,
    isOnline: Boolean = false,
    accentColor: Color = NoNetColors.PrimaryAccent,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.size(size)) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(NoNetColors.CardElevated)
                .border(
                    width = 1.dp,
                    color = if (isOnline) accentColor.copy(alpha = 0.5f) else NoNetColors.BorderSubtle,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initials.take(2).uppercase(),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                color = NoNetColors.PrimaryText
            )
        }
        if (isOnline) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(size * 0.26f)
                    .clip(CircleShape)
                    .background(NoNetColors.Background)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(NoNetColors.PrimaryAccent)
            )
        }
    }
}

/**
 * Quiet status indicator: subtle dot + sentence-case text, no loud glowing pill.
 */
@Composable
fun StatusPill(
    label: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = NoNetColors.SecondaryText
        )
    }
}

@Composable
fun NoNetCard(
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = NoNetColors.CardBackground,
        border = BorderStroke(
            width = 1.dp,
            color = if (highlighted) NoNetColors.BorderActive else NoNetColors.BorderSubtle
        )
    ) {
        content()
    }
}

@Composable
fun QrCodeView(
    payload: String,
    size: Dp = 180.dp,
    modifier: Modifier = Modifier
) {
    val bitmap = remember(payload) { generateQrBitmap(payload, 512) }
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFF4F7F2))
            .padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Identity QR code",
                modifier = Modifier.size(size - 24.dp)
            )
        }
    }
}

private fun generateQrBitmap(content: String, sizePx: Int): Bitmap? {
    return runCatching {
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        for (x in 0 until sizePx) {
            for (y in 0 until sizePx) {
                bitmap.setPixel(x, y, if (matrix[x, y]) 0xFF090B0A.toInt() else 0xFFF4F7F2.toInt())
            }
        }
        bitmap
    }.getOrNull()
}

@Composable
fun IncomingConnectionDialog(
    request: PendingConnectionRequest,
    onAccept: () -> Unit,
    onReject: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onReject,
        containerColor = NoNetColors.CardBackground,
        titleContentColor = NoNetColors.PrimaryText,
        textContentColor = NoNetColors.SecondaryText,
        shape = RoundedCornerShape(18.dp),
        title = {
            Text("Connection request", style = MaterialTheme.typography.titleMedium)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "${request.username} wants to connect over Bluetooth.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NoNetColors.PrimaryText
                )
                Text(
                    text = "ID ${request.peerId.take(12).uppercase()}",
                    style = MaterialTheme.typography.labelMedium,
                    color = NoNetColors.SecondaryText
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onAccept,
                colors = ButtonDefaults.buttonColors(
                    containerColor = NoNetColors.PrimaryAccent,
                    contentColor = NoNetColors.Background
                ),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Accept", fontWeight = FontWeight.Medium)
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onReject,
                border = BorderStroke(1.dp, NoNetColors.BorderSubtle),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Decline", color = NoNetColors.SecondaryText)
            }
        }
    )
}
