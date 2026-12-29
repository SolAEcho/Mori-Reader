package com.mori.reader.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import com.mori.reader.data.MoriTheme

private val LocalColors = staticCompositionLocalOf { WhiteColors }

object Mori {
    val colors: MoriColors
        @Composable @ReadOnlyComposable
        get() = LocalColors.current
}

fun MoriTheme.colors() = when (this) {
    MoriTheme.White -> WhiteColors
    MoriTheme.Paper -> PaperColors
    MoriTheme.Dark -> DarkColors
}

@Composable
fun MoriReaderTheme(theme: MoriTheme, content: @Composable () -> Unit) {
    val c = theme.colors()
    val base = if (theme == MoriTheme.Dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = c.accent,
        onPrimary = c.surface,
        primaryContainer = c.accentSoft,
        onPrimaryContainer = c.text,
        secondaryContainer = c.accentSoft,
        onSecondaryContainer = c.text,
        background = c.bg,
        onBackground = c.text,
        surface = c.bg,
        onSurface = c.text,
        surfaceVariant = c.surface,
        onSurfaceVariant = c.muted,
        surfaceContainerLowest = c.surface,
        surfaceContainerLow = c.surface,
        surfaceContainer = c.surface,
        surfaceContainerHigh = c.surface,
        surfaceContainerHighest = c.line,
        outline = c.muted,
        outlineVariant = c.line,
    )
    CompositionLocalProvider(LocalColors provides c) {
        MaterialTheme(colorScheme = scheme, typography = Typography(), content = content)
    }
}
