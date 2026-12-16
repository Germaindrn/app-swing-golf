package app.swinggolf.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.swinggolf.diag.CamStatic
import app.swinggolf.diag.DiagnosticViewModel
import app.swinggolf.diag.Level
import app.swinggolf.diag.TestResult
import app.swinggolf.diag.shutterText

@Composable
fun DiagnosticScreen(onBack: () -> Unit, vm: DiagnosticViewModel = viewModel()) {
    val ctx = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (ok) vm.runLive()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            RoundButton("‹", onClick = onBack, background = Surface1)
            Spacer(Modifier.height(12.dp))
            Text("Diagnostic caméra", fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Text(
                "Ce que le téléphone permet vraiment à une application : cadence, ralenti, temps de pose.",
                color = Muted, fontSize = 15.sp,
            )
        }

        item {
            Section {
                Text(
                    "Les essais enregistrent 3 secondes de vidéo dans chaque mode (normal, pose courte, ralenti) " +
                        "et comptent les images réellement obtenues. Fais-les en pleine lumière, téléphone posé.",
                    fontSize = 15.sp,
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { if (granted) vm.runLive() else askCamera.launch(Manifest.permission.CAMERA) },
                    enabled = !state.running,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (state.results.isEmpty()) "Lancer les essais" else "Relancer les essais") }
                if (state.running || state.progress.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.running) {
                            CircularProgressIndicator(Modifier.width(18.dp).height(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                        }
                        Text(state.progress, color = Muted, fontSize = 14.sp)
                    }
                }
            }
        }

        item { Header("Verdict") }
        item {
            Section {
                vm.verdicts(state).forEach { v ->
                    val (icon, color) = when (v.level) {
                        Level.OK -> "✅" to Green
                        Level.WARN -> "⚠️" to Orange
                        Level.BAD -> "❌" to Red
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .background(color.copy(alpha = .14f), RoundedCornerShape(14.dp))
                            .padding(10.dp),
                    ) {
                        Text(icon, fontSize = 18.sp)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(v.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            if (v.detail.isNotEmpty()) Text(v.detail, color = Muted, fontSize = 13.sp)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { copy(ctx, vm.reportText()) }) { Text("Copier le rapport") }
                    OutlinedButton(onClick = { share(ctx, vm.reportText()) }) { Text("Partager") }
                }
            }
        }

        if (state.results.isNotEmpty()) {
            item { Header("Essais") }
            item { Section { state.results.forEach { ResultRow(it) } } }
        }

        item { Header("Caméras (${state.cameras.size})") }
        state.staticError?.let { item { Text(it, color = Red) } }
        items(state.cameras, key = { it.id }) { CameraCard(it) }
    }
}

@Composable
private fun Header(text: String) =
    Text(text.uppercase(), color = Muted, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp, top = 12.dp))

@Composable
private fun Section(content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) { Column(Modifier.padding(16.dp)) { content() } }
}

@Composable
private fun ResultRow(r: TestResult) {
    Column(Modifier.padding(vertical = 6.dp)) {
        Text("Caméra ${r.spec.camId} · ${r.spec.label}", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Text("${r.spec.size.width}×${r.spec.size.height}", color = Muted, fontSize = 13.sp)
        if (r.error != null) {
            Text(r.error, color = Red, fontSize = 13.sp)
        } else {
            val fps = r.fileFps ?: r.sensorFps ?: 0.0
            val color = if (fps >= r.spec.fps.upper * .9) Green else if (fps >= 50) Orange else Red
            Text(
                // En ralenti, Android regroupe les images par paquets : seule la cadence du fichier est juste.
                "Fichier : ${fmt(r.fileFps)} im/s (${r.fileFrames ?: "?"} images)" +
                    if (r.spec.highSpeed) "" else " · capteur : ${fmt(r.sensorFps)} im/s",
                color = color, fontSize = 14.sp,
            )
            Text("Pose ${shutterText(r.exposureNs)} · ISO ${r.iso ?: "?"}", color = Muted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun CameraCard(c: CamStatic) {
    Section {
        val tags = buildList {
            if (c.hidden) add("cachée")
            c.physicalOf?.let { add("physique de $it") }
        }
        Text(
            "Caméra ${c.id} · ${c.facing} · ${c.lensName}" + if (tags.isEmpty()) "" else " (${tags.joinToString()})",
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        Info("Focale", "${c.focalMm.joinToString { "%.1f".format(it) }} mm" + if (c.eqMm.isEmpty()) "" else " (éq. ${c.eqMm.joinToString()} mm)")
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

@Composable
private fun Info(k: String, v: String) {
    Row(Modifier.padding(vertical = 2.dp)) {
        Text(k, color = Muted, fontSize = 14.sp, modifier = Modifier.width(118.dp))
        Text(v, fontSize = 14.sp)
    }
}

private fun fmt(d: Double?) = d?.let { "%.1f".format(it) } ?: "?"

private fun copy(ctx: Context, text: String) {
    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Diagnostic caméra", text))
    Toast.makeText(ctx, "Rapport copié", Toast.LENGTH_SHORT).show()
}

private fun share(ctx: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    ctx.startActivity(Intent.createChooser(send, "Partager le rapport"))
}
