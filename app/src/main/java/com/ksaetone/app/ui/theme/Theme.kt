package com.ksaetone.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Colors = darkColorScheme(
    primary = Amber,
    onPrimary = Ink,
    primaryContainer = AmberDark,
    onPrimaryContainer = Color.White,
    secondary = Color.White,
    onSecondary = Ink,
    secondaryContainer = AmberDark,
    onSecondaryContainer = Color.White,
    tertiary = Amber,
    onTertiary = Ink,
    tertiaryContainer = AmberDark,
    onTertiaryContainer = Color.White,
    background = Ink,
    onBackground = Color.White,
    surface = Ink,
    onSurface = Color.White,
    surfaceVariant = InkControl,
    onSurfaceVariant = MistDim,
    surfaceContainerLowest = Ink,
    surfaceContainerLow = InkRaised,
    surfaceContainer = InkRaised,
    surfaceContainerHigh = InkControl,
    surfaceContainerHighest = InkControl,
    outline = MistDim,
    outlineVariant = InkLine,
)

/** The app is always dark, whatever the phone is set to. */
@Composable
fun KsaeToneTheme(content: @Composable () -> Unit) {
    MaterialTheme(Colors, typography = Typography, content = content)
}
