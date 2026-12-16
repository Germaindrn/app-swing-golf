package app.swinggolf.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

val Green = Color(0xFF30D158)
val Orange = Color(0xFFFF9F0A)
val Red = Color(0xFFFF453A)
val Muted = Color(0x9EEBEBF5)

private val Scheme = darkColorScheme(
    primary = Green,
    onPrimary = Color.Black,
    secondary = Color(0xFF0A84FF),
    background = Color.Black,
    onBackground = Color.White,
    surface = Color(0xFF1C1C1E),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF2C2C2E),
    onSurfaceVariant = Muted,
)

@Composable
fun SwingGolfTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = Scheme) {
    // Les écrans dessinent leur fond noir eux-mêmes, hors d'une Surface : le texte doit être blanc par défaut.
    CompositionLocalProvider(LocalContentColor provides Color.White, content = content)
}
