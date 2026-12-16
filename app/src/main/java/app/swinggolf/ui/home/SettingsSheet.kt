package app.swinggolf.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import app.swinggolf.data.Settings
import app.swinggolf.ui.AppSheet
import app.swinggolf.ui.HLine
import app.swinggolf.ui.Label
import app.swinggolf.ui.Segmented
import app.swinggolf.ui.Space
import app.swinggolf.ui.TextAction
import app.swinggolf.ui.Touch
import app.swinggolf.ui.Typo
import app.swinggolf.ui.Ui

/** Réglages dans une feuille inférieure : main, qualité, cadence, lien vers le diagnostic. */
@Composable
fun SettingsSheet(s: Settings, onDismiss: () -> Unit, onDiagnostic: () -> Unit) {
    var left by remember { mutableStateOf(s.leftHanded) }
    var quality by remember { mutableIntStateOf(if (s.fullHd) 0 else 1) }
    var rate by remember { mutableIntStateOf(if (s.fps == 120) 1 else 0) }

    AppSheet(title = "Réglages", onDismiss = onDismiss) {
        // Toute la ligne bascule l'interrupteur (cible bien plus grande que 48 px).
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Touch.key)
                .toggleable(left, role = Role.Switch) { left = it; s.leftHanded = it },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Gaucher", color = Ui.Ink, style = Typo.bodyStrong)
                Text("Inverse le sens pour l'analyse du corps.", color = Ui.Ink3, style = Typo.body)
            }
            Box(Modifier.width(Space.s16))
            Switch(
                checked = left,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Ui.Surface,
                    checkedTrackColor = Ui.Ink,
                    checkedBorderColor = Ui.Ink,
                    uncheckedThumbColor = Ui.Ink3,
                    uncheckedTrackColor = Ui.Bg,
                    uncheckedBorderColor = Ui.Ink3,
                ),
            )
        }

        Box(Modifier.height(Space.s32))
        Label("Qualité")
        Box(Modifier.height(Space.s8))
        Segmented(
            options = listOf("1080p", "720p"),
            selected = quality,
            onSelect = { quality = it; s.fullHd = it == 0 },
            modifier = Modifier.fillMaxWidth(),
            labels = listOf("Qualité 1080p", "Qualité 720p"),
        )

        Box(Modifier.height(Space.s24))
        Label("Cadence")
        Box(Modifier.height(Space.s8))
        Segmented(
            options = listOf("240 i/s", "120 i/s"),
            selected = rate,
            onSelect = { rate = it; s.fps = if (it == 0) 240 else 120 },
            modifier = Modifier.fillMaxWidth(),
            labels = listOf("240 images par seconde", "120 images par seconde"),
        )
        Box(Modifier.height(Space.s8))
        Text(
            "240 i/s en 1080p donne le plus d'images pour suivre la balle. Passez en 720p si le téléphone chauffe.",
            color = Ui.Ink3,
            style = Typo.body,
        )

        Box(Modifier.height(Space.s32))
        HLine()
        Box(Modifier.height(Space.s8))
        // Le bouton texte a un retrait interne de 8 : on le décale pour aligner le texte sur la marge.
        TextAction("Diagnostic caméra", onDiagnostic, Modifier.offset(x = -Space.s8))
    }
}
