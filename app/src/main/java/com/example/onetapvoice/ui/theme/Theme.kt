package com.example.onetapvoice.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Mint = Color(0xFF4ADE80)
private val MintDeep = Color(0xFF06281A)
private val Sky = Color(0xFF7DD3FC)
private val Ink = Color(0xFF0B1220)
private val InkSurface = Color(0xFF141C2B)
private val InkVariant = Color(0xFF1D2739)
private val TextPrimary = Color(0xFFE7EEF8)
private val TextSecondary = Color(0xFF9FB0C7)
private val Hairline = Color(0xFF2C3A50)

private val OneTapColors = darkColorScheme(
    primary = Mint,
    onPrimary = MintDeep,
    primaryContainer = Color(0xFF16321F),
    onPrimaryContainer = Color(0xFFB7F7CD),
    secondary = Sky,
    onSecondary = Ink,
    background = Ink,
    onBackground = TextPrimary,
    surface = InkSurface,
    onSurface = TextPrimary,
    surfaceVariant = InkVariant,
    onSurfaceVariant = TextSecondary,
    outline = Hairline,
    outlineVariant = Hairline
)

@Composable
fun OneTapVoiceTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = OneTapColors,
        typography = Typography(),
        content = content
    )
}
