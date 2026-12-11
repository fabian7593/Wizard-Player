package com.wizardskull.example.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

private val WizardColorScheme = darkColorScheme(
    primary = NecroGreen,
    onPrimary = VoidBlack,
    primaryContainer = SkullGreen,
    onPrimaryContainer = SpiritWhite,
    secondary = SkullGreen,
    onSecondary = SpiritWhite,
    tertiary = NecroGreen,
    onTertiary = VoidBlack,
    background = VoidBlack,
    onBackground = SpiritWhite,
    surface = CardGreen,
    onSurface = SpiritWhite,
    surfaceVariant = ControlGreen,
    onSurfaceVariant = MistGreen,
    surfaceContainerHigh = CardGreen,
    outline = OutlineGreen,
    outlineVariant = OutlineGreen
)

@Composable
fun WizardPlayerTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = WizardColorScheme, typography = Typography) {
        CompositionLocalProvider(LocalContentColor provides WizardColorScheme.onBackground, content = content)
    }
}
