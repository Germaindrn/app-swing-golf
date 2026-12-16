package app.swinggolf.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.swinggolf.diag.CamStatic
import app.swinggolf.diag.DiagnosticViewModel
import app.swinggolf.diag.Level
import app.swinggolf.diag.TestResult
import app.swinggolf.diag.Verdict
import app.swinggolf.diag.shutterText

/**
 * Diagnostic caméra, écran clair : sections titrées par des labels, lignes séparées par 1 px,
 * aucune carte. Une seule action principale : lancer les essais.
 */
@Composable
fun DiagnosticScreen(onBack: () -> Unit, vm: DiagnosticViewModel = viewModel()) {
    val ctx = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var copied by remember { mutableStateOf(false) }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (ok) vm.runLive()
    }

    LazyColumn(
        Modifier
            .fillMaxSize()
            .background(Ui.Bg)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(bottom = Space.s48),
    ) {
        item(key = "top") {
            // Retour : cible de 48 dont le tracé tombe près de la marge de 24.
            Box(Modifier.padding(start = Space.s8, top = Space.s8)) {
                IconAction(Lucide.ChevronLeft, "Retour", onBack, tint = Ui.Ink)
            }
            Gap(Space.s8)
            Column(Modifier.padding(horizontal = Space.s24)) {
                Text("Diagnostic caméra", Modifier.semantics { heading() }, color = Ui.Ink, style = Typo.headline)
                Gap(Space.s8)
                Text(
                    "Ce que le téléphone permet vraiment à une application : cadence, ralenti, temps de pose.",
                    Modifier.widthIn(max = 480.dp),
                    color = Ui.Ink2,
                    style = Typo.body,
                )
            }
            Gap(Space.s48)
        }

        item(key = "tests") {
            Column(Modifier.padding(horizontal = Space.s24)) {
                Section("Essais en direct")
                Text(
                    "Chaque mode (normal, pose courte, ralenti) est filmé 3 secondes, puis les images obtenues sont comptées. " +
                        "Faites-les en pleine lumière, téléphone posé.",
                    Modifier.widthIn(max = 480.dp),
                    color = Ui.Ink,
                    style = Typo.body,
                )
                Gap(Space.s16)
                PrimaryButton(
                    text = if (state.results.isEmpty()) "Lancer les essais" else "Relancer les essais",
                    onClick = { if (granted) vm.runLive() else askCamera.launch(Manifest.permission.CAMERA) },
                    modifier = Modifier.fillMaxWidth(),
                    loading = state.running,
                )
                if (state.progress.isNotEmpty()) {
                    Gap(Space.s8)
                    Text(
                        state.progress,
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = Ui.Ink3,
                        style = Typo.tabular(Typo.body),
                    )
                }
            }
            Gap(Space.s48)
        }

        item(key = "verdict-title") { Column(Modifier.padding(horizontal = Space.s24)) { Section("Verdict") } }
        val verdicts = vm.verdicts(state)
        itemsIndexed(verdicts, key = { i, _ -> "verdict-$i" }) { i, v -> VerdictRow(v, divider = i < verdicts.lastIndex) }
        item(key = "report") {
            Gap(Space.s16)
            Row(
                Modifier.padding(horizontal = Space.s24),
                horizontalArrangement = Arrangement.spacedBy(Space.s16),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SecondaryButton("Copier le rapport", { copy(ctx, vm.reportText()); copied = true })
                TextAction("Partager", { share(ctx, vm.reportText()) })
            }
            if (copied) {
                Gap(Space.s8)
                Text(
                    "Rapport copié dans le presse-papiers.",
                    Modifier.padding(horizontal = Space.s24).semantics { liveRegion = LiveRegionMode.Polite },
                    color = Ui.Ink3,
                    style = Typo.body,
                )
            }
            Gap(Space.s48)
        }

        if (state.results.isNotEmpty()) {
            item(key = "results-title") { Column(Modifier.padding(horizontal = Space.s24)) { Section("Essais") } }
            itemsIndexed(state.results, key = { i, _ -> "result-$i" }) { i, r ->
                ResultRow(r, divider = i < state.results.lastIndex)
            }
            item(key = "gap-results") { Gap(Space.s48) }
        }

        item(key = "cams-title") {
            Column(Modifier.padding(horizontal = Space.s24)) {
                Section("Caméras (${state.cameras.size})")
                state.staticError?.let {
                    Text("Lecture des caméras impossible : $it", color = Ui.Error, style = Typo.body)
                    Gap(Space.s16)
                }
            }
        }
        cameras(state.cameras)
    }
}

@Composable
private fun Gap(h: androidx.compose.ui.unit.Dp) = Box(Modifier.height(h))

/** Titre de section : label en majuscules, 16 au-dessus du contenu. */
@Composable
private fun Section(text: String) {
    Label(text, Modifier.semantics { heading() })
    Gap(Space.s16)
}

private fun levelColor(l: Level): Color = when (l) {
    Level.OK -> Ui.Ok
    Level.WARN -> Ui.Warn
    Level.BAD -> Ui.Error
}

/** Le statut est toujours écrit, la pastille de couleur ne fait que le doubler. */
private fun levelText(l: Level): String = when (l) {
    Level.OK -> "Correct"
    Level.WARN -> "Limite"
    Level.BAD -> "Insuffisant"
}

@Composable
private fun VerdictRow(v: Verdict, divider: Boolean) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.s24)) {
        Column(Modifier.padding(vertical = Space.s16).semantics(mergeDescendants = true) {}) {
            // Statut : pastille de couleur (forme) + mot écrit en ink-2. Warn en texte n'atteint pas 4,5:1 sur bg.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s8)) {
                Box(Modifier.size(Space.s8).clip(Radius.pill).background(levelColor(v.level)))
                Label(levelText(v.level), color = Ui.Ink2)
            }
            Gap(Space.s8)
            Text(v.title, color = Ui.Ink, style = Typo.tabular(Typo.bodyStrong))
            if (v.detail.isNotEmpty()) Text(v.detail, color = Ui.Ink2, style = Typo.tabular(Typo.body))
        }
        if (divider) HLine()
    }
}

@Composable
private fun ResultRow(r: TestResult, divider: Boolean) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.s24)) {
        Column(Modifier.padding(vertical = Space.s16).semantics(mergeDescendants = true) {}) {
            Text("Caméra ${r.spec.camId} · ${r.spec.label}", color = Ui.Ink, style = Typo.bodyStrong)
            Text("${r.spec.size.width}×${r.spec.size.height}", color = Ui.Ink3, style = Typo.tabular(Typo.body))
            if (r.error != null) {
                Text("Échec : ${r.error}", color = Ui.Error, style = Typo.body)
            } else {
                val fps = r.fileFps ?: r.sensorFps ?: 0.0
                val low = fps < r.spec.fps.upper * .9
                Text(
                    // En ralenti, Android regroupe les images par paquets : seule la cadence du fichier est juste.
                    "Fichier : ${num(r.fileFps)} i/s (${r.fileFrames ?: "?"} images)" +
                        (if (r.spec.highSpeed) "" else " · capteur : ${num(r.sensorFps)} i/s") +
                        (if (low) " · sous les ${r.spec.fps.upper} i/s demandées" else ""),
                    color = Ui.Ink,
                    style = Typo.tabular(Typo.body),
                )
                Text("Pose ${shutterText(r.exposureNs)} · ISO ${r.iso ?: "?"}", color = Ui.Ink2, style = Typo.tabular(Typo.body))
            }
        }
        if (divider) HLine()
    }
}

private fun LazyListScope.cameras(cams: List<CamStatic>) {
    cams.forEachIndexed { i, c ->
        item(key = "cam-${c.id}") {
            Column(Modifier.fillMaxWidth().padding(horizontal = Space.s24)) {
                if (i > 0) HLine()
                Column(Modifier.padding(vertical = Space.s16)) {
                    val tags = buildList {
                        if (c.hidden) add("cachée")
                        c.physicalOf?.let { add("physique de $it") }
                    }
                    Text(
                        "Caméra ${c.id} · ${c.facing} · ${c.lensName}" + if (tags.isEmpty()) "" else " (${tags.joinToString()})",
                        color = Ui.Ink,
                        style = Typo.bodyStrong,
                    )
                    Gap(Space.s8)
                    Info("Focale", "${c.focalMm.joinToString { fmt(it.toDouble()) }} mm" + if (c.eqMm.isEmpty()) "" else " (éq. ${c.eqMm.joinToString()} mm)")
                    Info("Niveau", c.level)
                    Info("Cadences auto", c.aeFps.joinToString { if (it.lower == it.upper) "${it.upper}" else "${it.lower}–${it.upper}" })
                    Info("Vidéo max", c.videoMaxFps.entries.joinToString { "${it.key} : ${it.value}" }.ifEmpty { "?" })
                    Info(
                        "Ralenti",
                        if (c.highSpeed.isEmpty()) "aucun"
                        else c.highSpeed.entries.joinToString("\n") { (s, r) -> "${s.width}×${s.height} : ${r.map { it.upper }.distinct().joinToString()}" },
                    )
                    Info("Pose manuelle", if (c.manualSensor) "oui, ${shutterText(c.exposureNs?.upper)} → ${shutterText(c.exposureNs?.lower)}" else "non")
                    c.iso?.let { Info("ISO", "${it.lower}–${it.upper}") }
                    if (c.physicalIds.isNotEmpty()) Info("Physiques", c.physicalIds.joinToString())
                }
            }
        }
    }
}

/** Clé à gauche en ink-3, valeur alignée à gauche en chiffres tabulaires. */
@Composable
private fun Info(k: String, v: String) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(Space.s16)) {
        Text(k, Modifier.weight(.4f), color = Ui.Ink3, style = Typo.body)
        Text(v, Modifier.weight(.6f), color = Ui.Ink, style = Typo.tabular(Typo.body))
    }
}

/** Cadence au format français, ou « ? » si inconnue. */
private fun num(d: Double?) = d?.let { fmt(it) } ?: "?"

private fun copy(ctx: Context, text: String) {
    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Diagnostic caméra", text))
}

private fun share(ctx: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    ctx.startActivity(Intent.createChooser(send, "Partager le rapport"))
}
