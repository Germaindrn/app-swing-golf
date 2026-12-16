package app.swinggolf.ui

import android.app.Activity
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext

/**
 * Empêche la mise en veille tant que l'écran qui l'appelle est affiché.
 * Caméra : le téléphone est posé, personne ne le touche entre deux swings.
 * Revue et comparaison : on étudie une image arrêtée sans toucher l'écran.
 * Le drapeau est retiré en quittant l'écran ; l'écran peut toujours être éteint au bouton.
 */
@Composable
fun KeepScreenOn() {
    val window = (LocalContext.current as? Activity)?.window ?: return
    DisposableEffect(window) {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}
