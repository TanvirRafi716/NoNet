package com.nonet.messenger.ui.screens.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nonet.messenger.ui.components.NoNetLogoMark
import com.nonet.messenger.ui.theme.NoNetColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SplashScreen(
    onFinished: () -> Unit
) {
    val scale = remember { Animatable(0.84f) }
    val contentAlpha = remember { Animatable(0f) }
    val glowAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            scale.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
        }
        launch {
            contentAlpha.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
        }
        launch {
            glowAlpha.animateTo(0.28f, tween(900, easing = FastOutSlowInEasing))
            glowAlpha.animateTo(0.10f, tween(700, easing = FastOutSlowInEasing))
        }
        delay(1750)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NoNetColors.Background),
        contentAlignment = Alignment.Center
    ) {
        // Subtle fading radial green light behind logo
        Canvas(modifier = Modifier.size(320.dp)) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        NoNetColors.PrimaryAccent.copy(alpha = glowAlpha.value),
                        NoNetColors.SecondaryAccent.copy(alpha = glowAlpha.value * 0.35f),
                        Color.Transparent
                    ),
                    center = Offset(size.width / 2f, size.height / 2f),
                    radius = size.minDimension / 2f
                )
            )
        }

        Column(
            modifier = Modifier
                .scale(scale.value)
                .alpha(contentAlpha.value),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            NoNetLogoMark(size = 86.dp, animated = true)
            Spacer(Modifier.height(22.dp))
            Text(
                text = "NoNet",
                style = MaterialTheme.typography.displaySmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.8).sp
                ),
                color = NoNetColors.PrimaryText
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Stay Connected. Stay Offline.",
                style = MaterialTheme.typography.bodyMedium,
                color = NoNetColors.SecondaryText
            )
        }
    }
}
