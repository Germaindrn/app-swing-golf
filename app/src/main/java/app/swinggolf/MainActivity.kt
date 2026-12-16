package app.swinggolf

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.swinggolf.ui.DiagnosticScreen
import app.swinggolf.ui.SwingGolfTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SwingGolfTheme { DiagnosticScreen() }
        }
    }
}
