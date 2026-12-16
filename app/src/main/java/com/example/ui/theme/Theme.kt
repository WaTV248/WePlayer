package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val LayarTvDarkScheme = darkColorScheme(
    primary = SteelBright,
    onPrimary = TextPrimary,
    primaryContainer = SteelFocus,
    onPrimaryContainer = TextPrimary,
    secondary = AmberBright,
    onSecondary = SlateCanvas,
    secondaryContainer = AmberFocus,
    onSecondaryContainer = TextPrimary,
    tertiary = EmeraldAction,
    background = SlateCanvas,
    onBackground = TextPrimary,
    surface = SlateSurface,
    onSurface = TextPrimary,
    surfaceVariant = SlateSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = DividerSubtle,
    error = CrimsonLive,
    onError = TextPrimary
)

@Composable
fun LayarTvTheme(
    useAmberAccent: Boolean = true,
    content: @Composable () -> Unit
) {
    val scheme = if (useAmberAccent) {
        LayarTvDarkScheme
    } else {
        LayarTvDarkScheme.copy(
            secondary = SteelBright,
            secondaryContainer = SteelFocus
        )
    }

    MaterialTheme(
        colorScheme = scheme,
        typography = Typography,
        content = content
    )
}
