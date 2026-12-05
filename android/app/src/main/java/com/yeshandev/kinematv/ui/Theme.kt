package com.yeshandev.kinematv.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

object Palette {
    val background = Color(0xFF0E0F13)
    val surface = Color(0xFF1A1C22)
    val surfaceHigh = Color(0xFF262932)
    val text = Color(0xFFEDEEF2)
    val muted = Color(0xFFA9ADB8)
    val accent = Color(0xFFE8B04A)
    val onAccent = Color(0xFF1B1405)
    val error = Color(0xFFFF8A80)
    val ok = Color(0xFF7BD88F)
    /** A panel on the background (settings detail). */
    val panel = Color(0xFF15171C)
    /** A card inside a panel. */
    val raised = Color(0xFF1F2229)
    val outline = Color(0xFF3A3E49)
    val hairline = Color(0xFF2C2F38)
}

/**
 * Shared gaps: the same kind of thing is spaced the same on every screen.
 * Use these instead of a number in a new row of buttons or chips.
 */
object Spacing {
    /** Between buttons in a row. A focused button grows, so this keeps it clear of its neighbour. */
    val buttons = 16.dp
    /** Between chips and tabs, which barely grow when focused. */
    val chips = 10.dp
}

@Composable
fun KinemaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.accent,
            onPrimary = Palette.onAccent,
            secondary = Palette.accent,
            onSecondary = Palette.onAccent,
            background = Palette.background,
            onBackground = Palette.text,
            surface = Palette.surface,
            onSurface = Palette.text,
            surfaceVariant = Palette.surfaceHigh,
            onSurfaceVariant = Palette.muted,
            error = Palette.error,
            border = Palette.accent,
            borderVariant = Palette.surfaceHigh,
        ),
        content = content,
    )
}
