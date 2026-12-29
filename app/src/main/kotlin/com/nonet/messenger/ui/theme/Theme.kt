package com.nonet.messenger.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val NoNetDarkColorScheme = darkColorScheme(
    primary = NoNetColors.PrimaryAccent,
    onPrimary = NoNetColors.Background,
    primaryContainer = NoNetColors.AccentSoft,
    onPrimaryContainer = NoNetColors.PrimaryAccent,
    secondary = NoNetColors.SecondaryAccent,
    onSecondary = NoNetColors.Background,
    secondaryContainer = NoNetColors.SecondaryAccentSoft,
    onSecondaryContainer = NoNetColors.SecondaryAccent,
    background = NoNetColors.Background,
    onBackground = NoNetColors.PrimaryText,
    surface = NoNetColors.SecondaryBackground,
    onSurface = NoNetColors.PrimaryText,
    surfaceVariant = NoNetColors.CardBackground,
    onSurfaceVariant = NoNetColors.SecondaryText,
    outline = NoNetColors.BorderSubtle,
    error = NoNetColors.Error,
    onError = NoNetColors.Background
)

@Composable
fun NoNetTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NoNetDarkColorScheme,
        typography = NoNetTypography,
        content = content
    )
}
