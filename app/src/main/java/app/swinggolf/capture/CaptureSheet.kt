package app.swinggolf.capture

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.swinggolf.capture.CaptureViewModel.Companion.AFTER_US
import app.swinggolf.capture.CaptureViewModel.Companion.BEFORE_US
import app.swinggolf.capture.CaptureViewModel.Companion.MAX_MANUAL_US
import app.swinggolf.capture.CaptureViewModel.Companion.PRE_ROLL_US
import app.swinggolf.diag.shutterText
import app.swinggolf.ui.AppSheet
import app.swinggolf.ui.HLine
import app.swinggolf.ui.Label
import app.swinggolf.ui.Space
import app.swinggolf.ui.TextAction
import app.swinggolf.ui.Touch
import app.swinggolf.ui.Typo
import app.swinggolf.ui.Ui
import app.swinggolf.ui.fmt
import kotlin.math.roundToInt

/** Réglages de prise : feuille claire (jamais de verre ici, DESIGN.md §0). */
@Composable
internal fun CaptureSettingsSheet(
    config: HsConfig,
    state: CaptureUiState,
    vm: CaptureViewModel,
    onAskAudio: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Le micro n'écoute que pendant que la feuille est ouverte, pour régler la sensibilité.
    DisposableEffect(Unit) {
        vm.setMeter(true)
        onDispose { vm.setMeter(false) }
    }
    AppSheet("Réglages de prise", onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            val auto = state.mode == CaptureMode.AUTO
            Label(if (auto) "Mode Auto" else "Mode Manuel")
            Spacer(Modifier.height(Space.s8))
            Text(
                if (auto) "Chaque impact entendu garde ${secs(BEFORE_US)}\u00A0s avant et ${secs(AFTER_US)}\u00A0s après."
                else "Le clip commence ${secs(PRE_ROLL_US)}\u00A0s avant l'appui et s'arrête au second appui, ${secs(MAX_MANUAL_US)}\u00A0s au plus.",
                color = Ui.Ink2,
                style = Typo.body,
            )
            if (!state.audioAllowed) {
                Spacer(Modifier.height(Space.s8))
                Text("Le micro n'est pas autorisé : le mode Auto ne peut pas entendre l'impact.", color = Ui.Ink2, style = Typo.body)
                TextAction("Autoriser le micro", onAskAudio)
            }

            if (config.evRange.lower < config.evRange.upper) {
                Spacer(Modifier.height(Space.s32))
                SliderRow(
                    label = "Exposition",
                    value = evText(state.ev * config.evStep),
                    current = state.ev.toFloat(),
                    range = config.evRange.lower.toFloat()..config.evRange.upper.toFloat(),
                    steps = config.evRange.upper - config.evRange.lower - 1,
                    onChange = { vm.setEv(it.roundToInt()) },
                )
                Text("Baissez-la si la balle est floue ou le ciel blanc.", color = Ui.Ink3, style = Typo.body)
            }

            if (auto) {
                Spacer(Modifier.height(Space.s32))
                SliderRow(
                    label = "Sensibilité au son",
                    value = "${state.sensitivity} sur 10",
                    current = state.sensitivity.toFloat(),
                    range = 1f..10f,
                    steps = 8,
                    onChange = { vm.setSensitivity(it.roundToInt()) },
                )
                val level = vm.soundLevel.collectAsStateWithLifecycle()
                val above = level.value >= state.threshold
                MicMeter(
                    level,
                    state.threshold,
                    Modifier
                        .fillMaxWidth()
                        .semantics {
                            contentDescription = "Niveau du micro et seuil de déclenchement"
                            stateDescription = if (above) "au-dessus du seuil" else "sous le seuil"
                        },
                )
                Spacer(Modifier.height(Space.s8))
                // Texte en plus de la barre : l'état ne passe pas par la seule couleur.
                Text(
                    if (above) "Au-dessus du seuil : ce bruit déclencherait un enregistrement."
                    else "Frappez une balle : le pic doit dépasser le trait.",
                    color = Ui.Ink3,
                    style = Typo.body,
                )
            }

            Spacer(Modifier.height(Space.s32))
            HLine()
            Spacer(Modifier.height(Space.s16))
            LiveLine(vm, config)
        }
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: String,
    current: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label(label, Modifier.weight(1f))
        Text(value, color = Ui.Ink, style = Typo.tabular(Typo.bodyStrong))
    }
    Slider(
        value = current,
        onValueChange = onChange,
        valueRange = range,
        steps = steps,
        modifier = Modifier.fillMaxWidth().heightIn(min = Touch.min).semantics { contentDescription = label },
        colors = SliderDefaults.colors(
            thumbColor = Ui.Accent,
            activeTrackColor = Ui.Ink,
            inactiveTrackColor = Ui.Line,
            // Pas de points de graduation : 24 crans d'exposition en faisaient une ligne pointillée illisible.
            activeTickColor = Color.Transparent,
            inactiveTickColor = Color.Transparent,
        ),
    )
}

/** Cadence réellement reçue, temps de pose et ISO : lu ici pour ne recomposer que cette ligne. */
@Composable
private fun LiveLine(vm: CaptureViewModel, config: HsConfig) {
    val live by vm.live.collectAsStateWithLifecycle()
    val measured = if (live.measuredFps > 0) "${fmt(live.measuredFps)}\u00A0i/s mesurées" else "cadence en cours de mesure"
    val exposure = if (live.exposureNs > 0) " · ${shutterText(live.exposureNs)} · ISO ${live.iso}" else ""
    Label("Caméra")
    Spacer(Modifier.height(Space.s8))
    Text(
        "${config.fps}\u00A0i/s demandées, $measured$exposure",
        color = Ui.Ink2,
        style = Typo.tabular(Typo.body),
        modifier = Modifier.padding(bottom = Space.s8),
    )
}

/** « 5 », « 2,5 » : durée en secondes à partir de microsecondes. */
internal fun secs(us: Long): String = if (us % 1_000_000 == 0L) "${us / 1_000_000}" else fmt(us / 1e6)

/** « −0,7 IL », « +1,0 IL », « 0 IL ». */
private fun evText(il: Double): String =
    if (il == 0.0) "0 IL" else (if (il > 0) "+" else "−") + fmt(kotlin.math.abs(il)) + " IL"
