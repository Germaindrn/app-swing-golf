package app.swinggolf.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/** Rôles Material pointés sur les tokens de [Ui], pour la palette donnée. */
private fun scheme(p: Palette) = if (p.dark) darkColorScheme(
    primary = Ui.Accent, onPrimary = Ui.OnAccent,
    secondary = p.ink2, onSecondary = p.surface,
    background = p.bg, onBackground = p.ink,
    surface = p.surface, onSurface = p.ink,
    surfaceVariant = p.bg, onSurfaceVariant = p.ink2,
    surfaceContainerLowest = p.surface, surfaceContainerLow = p.surface, surfaceContainer = p.surface,
    surfaceContainerHigh = p.surface, surfaceContainerHighest = p.surface,
    outline = p.line, outlineVariant = p.line,
    error = p.error, onError = p.bg,
) else lightColorScheme(
    primary = Ui.Accent, onPrimary = Ui.OnAccent,
    secondary = p.ink2, onSecondary = p.surface,
    background = p.bg, onBackground = p.ink,
    surface = p.surface, onSurface = p.ink,
    surfaceVariant = p.bg, onSurfaceVariant = p.ink2,
    surfaceContainerLowest = p.surface, surfaceContainerLow = p.surface, surfaceContainer = p.surface,
    surfaceContainerHigh = p.surface, surfaceContainerHighest = p.surface,
    outline = p.line, outlineVariant = p.line,
    error = p.error, onError = p.surface,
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

/** Thème de l'appli : clair ou sombre selon le thème de l'appareil (DESIGN.md §3). */
@Composable
fun SwingGolfTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val palette = if (dark) DarkPalette else LightPalette
    // La palette est lue partout via Ui.* : on la pose avant de composer les écrans
    // (MainActivity la pose déjà avant setContent ; ceci couvre un changement sans recréation).
    if (Ui.palette !== palette) Ui.palette = palette
    MaterialTheme(colorScheme = scheme(palette), typography = AppTypography) {
        CompositionLocalProvider(LocalContentColor provides palette.ink, content = content)
    }
}
