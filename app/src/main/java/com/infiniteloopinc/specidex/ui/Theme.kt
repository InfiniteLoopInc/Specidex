package com.infiniteloopinc.specidex.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Bg = Color(0xFF10171A)
val CardBg = Color(0xFF172226)
val Muted = Color(0xFFA9BAB3)

private val Scheme = darkColorScheme(
    primary = Color(0xFF74C69D),
    onPrimary = Color(0xFF08261A),
    secondary = Color(0xFFFFB703),
    onSecondary = Color(0xFF2B1D00),
    background = Bg,
    onBackground = Color(0xFFE8F0EC),
    surface = CardBg,
    onSurface = Color(0xFFE8F0EC),
    surfaceVariant = Color(0xFF213036),
    onSurfaceVariant = Muted,
    outline = Color(0xFF3A4C52),
)

@Composable
fun SpecidexTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, content = content)
}
