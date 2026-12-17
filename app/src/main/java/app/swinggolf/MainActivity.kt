package app.swinggolf

import android.graphics.Color as AColor
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import app.swinggolf.capture.CaptureScreen
import app.swinggolf.ui.CompareScreen
import app.swinggolf.ui.DarkPalette
import app.swinggolf.ui.LightPalette
import app.swinggolf.ui.DiagnosticScreen
import app.swinggolf.ui.GlassBackdrop
import app.swinggolf.ui.HomeScreen
import app.swinggolf.ui.PlayerScreen
import app.swinggolf.ui.SwingGolfTheme
import app.swinggolf.ui.Ui

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Palette claire ou sombre selon le thème de l'appareil, posée avant le premier affichage.
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        Ui.palette = if (night) DarkPalette else LightPalette
        // Test du verre (build debug) : --el glassMs N impose l'intervalle entre deux copies (0 = à chaque image),
        // --el glassMs -1 garde la cadence normale ; dans les deux cas, copies/s et coût sont journalisés (tag Glass).
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0 && intent?.hasExtra("glassMs") == true) {
            val ms = intent.getLongExtra("glassMs", -1)
            GlassBackdrop.intervalOverrideMs = ms.takeIf { it >= 0 }
            GlassBackdrop.statsEnabled = true
        }
        setContent {
            SwingGolfTheme {
                // Navigation simple : "home", "capture", "diag", "clip:<id>" ou "compare:<id>[:<ref>]".
                // Écran de départ forçable pour les tests : adb shell am start -n app.swinggolf/.MainActivity --es screen capture
                val start = intent?.getStringExtra("screen") ?: "home"
                var screen by rememberSaveable { mutableStateOf(start) }
                // Écran où revenir en quittant un swing (l'accueil ou la caméra).
                var back by rememberSaveable { mutableStateOf("home") }
                val home = { screen = "home" }
                fun open(id: String, from: String) {
                    back = from
                    screen = "clip:$id"
                }

                // Barre d'état : icônes claires sur la vidéo ou en mode sombre, foncées sur bg clair.
                // Barre de navigation : sur la caméra elle est sur video-bg ; en revue et comparaison
                // elle est sur le bas bg de l'écran, donc elle suit le thème.
                val video = screen == "capture" || screen.startsWith("clip:") || screen.startsWith("compare:")
                val dark = Ui.isDark
                LaunchedEffect(screen, dark) {
                    val light = SystemBarStyle.light(AColor.TRANSPARENT, Ui.Ink.toArgb())
                    val darkStyle = SystemBarStyle.dark(AColor.TRANSPARENT)
                    enableEdgeToEdge(
                        statusBarStyle = if (video || dark) darkStyle else light,
                        navigationBarStyle = if (screen == "capture" || dark) darkStyle else light,
                    )
                }

                when {
                    screen == "capture" -> CaptureScreen(onBack = home, onOpenClip = { open(it, "capture") })
                    screen == "diag" -> {
                        BackHandler(onBack = home)
                        DiagnosticScreen(onBack = home)
                    }
                    screen.startsWith("clip:") -> {
                        val id = screen.removePrefix("clip:")
                        PlayerScreen(
                            clipId = id,
                            onBack = { screen = back },
                            onCompare = { screen = "compare:$id" },
                        )
                    }
                    screen.startsWith("compare:") -> {
                        val parts = screen.removePrefix("compare:").split(":")
                        val id = parts[0]
                        CompareScreen(
                            clipId = id,
                            refId = parts.getOrNull(1),
                            onBack = { screen = "clip:$id" },
                            onPickRef = { ref -> screen = "compare:$id:$ref" },
                        )
                    }
                    else -> HomeScreen(
                        onCapture = { screen = "capture" },
                        onOpenClip = { open(it, "home") },
                        onDiagnostic = { screen = "diag" },
                    )
                }
            }
        }
    }
}
