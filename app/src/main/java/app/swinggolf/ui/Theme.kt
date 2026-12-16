package app.swinggolf.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/** Thème clair de DESIGN.md : tous les rôles Material pointent sur les tokens de [Ui]. */
private val Scheme = lightColorScheme(
    primary = Ui.Accent,
    onPrimary = Ui.OnAccent,
    secondary = Ui.Ink2,
    onSecondary = Ui.Surface,
    background = Ui.Bg,
    onBackground = Ui.Ink,
    surface = Ui.Surface,
    onSurface = Ui.Ink,
    surfaceVariant = Ui.Bg,
    onSurfaceVariant = Ui.Ink2,
    surfaceContainerLowest = Ui.Surface,
    surfaceContainerLow = Ui.Surface,
    surfaceContainer = Ui.Surface,
    surfaceContainerHigh = Ui.Surface,
    surfaceContainerHighest = Ui.Surface,
    outline = Ui.Line,
    outlineVariant = Ui.Line,
    error = Ui.Error,
    onError = Ui.Surface,
)

/** Instrument Sans partout, Bricolage pour titres et chiffres : aucune police système (Roboto interdit). */
private val AppTypography = Typography(
    displayLarge = Typo.metric,
    displayMedium = Typo.metric,
    displaySmall = Typo.headline,
    headlineLarge = Typo.headline,
    headlineMedium = Typo.headline,
    headlineSmall = Typo.title,
    titleLarge = Typo.title,
    titleMedium = Typo.bodyStrong,
    titleSmall = Typo.bodyStrong,
    bodyLarge = Typo.body,
    bodyMedium = Typo.body,
    bodySmall = Typo.body,
    labelLarge = Typo.bodyStrong,
    labelMedium = Typo.label,
    labelSmall = Typo.label,
)

@Composable
fun SwingGolfTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = Scheme, typography = AppTypography) {
        CompositionLocalProvider(LocalContentColor provides Ui.Ink, content = content)
    }
