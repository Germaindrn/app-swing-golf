package app.swinggolf

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.swinggolf.capture.CaptureScreen
import app.swinggolf.ui.DiagnosticScreen
import app.swinggolf.ui.HomeScreen
import app.swinggolf.ui.PlayerScreen
import app.swinggolf.ui.SwingGolfTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SwingGolfTheme {
                // Navigation simple : "home", "capture", "diag" ou "clip:<id>".
                var screen by rememberSaveable { mutableStateOf("home") }
                val home = { screen = "home" }
                when {
                    screen == "capture" -> CaptureScreen(onBack = home, onOpenClip = { screen = "clip:$it" })
                    screen == "diag" -> {
                        BackHandler(onBack = home)
                        DiagnosticScreen()
                    }
                    screen.startsWith("clip:") -> PlayerScreen(clipId = screen.removePrefix("clip:"), onBack = home)
                    else -> HomeScreen(
                        onCapture = { screen = "capture" },
                        onOpenClip = { screen = "clip:$it" },
                        onDiagnostic = { screen = "diag" },
                    )
                }
            }
        }
    }
}
