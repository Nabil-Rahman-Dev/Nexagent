package com.nabil.nexagnet.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val NexAgentDarkColorScheme = darkColorScheme(
    primary = ElectricBlue,
    onPrimary = Color.White,
    primaryContainer = DeepIndigo,
    onPrimaryContainer = TextPrimary,
    secondary = NeonViolet,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF281B54),
    onSecondaryContainer = Color(0xFFE9D5FF),
    tertiary = CyberCyan,
    onTertiary = ObsidianBlack,
    background = ObsidianBlack,
    onBackground = TextPrimary,
    surface = DeepSpaceSurface,
    onSurface = TextPrimary,
    surfaceVariant = ElevatedCardSurface,
    onSurfaceVariant = TextSecondary,
    outline = GlassBorder,
    error = CrimsonStop,
    onError = Color.White
)

private val NexAgentShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun NexAgentTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = NexAgentDarkColorScheme,
        typography = NexAgentTypography,
        shapes = NexAgentShapes,
        content = content
    )
}
