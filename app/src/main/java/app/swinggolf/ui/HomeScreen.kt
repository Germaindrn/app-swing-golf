package app.swinggolf.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.swinggolf.analysis.AnalysisQueue
import app.swinggolf.data.ClipMeta
import app.swinggolf.data.ClipStore
import app.swinggolf.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun HomeScreen(onCapture: () -> Unit, onOpenClip: (String) -> Unit, onDiagnostic: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { ClipStore.get(ctx) }
    val settings = remember { Settings(ctx) }
    val clips by store.clips.collectAsStateWithLifecycle()
    val progress by AnalysisQueue.progress.collectAsStateWithLifecycle()
    val version by store.version.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Swing Golf", fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text("Ralenti à 240 images/s, tracé de la balle, analyse du corps.", color = Muted, fontSize = 15.sp)
        }
        item {
            Button(onClick = onCapture, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Text("Filmer des swings", fontSize = 18.sp)
            }
        }

        item { SectionTitle("Swings (${clips.size})") }
        if (clips.isEmpty()) {
            item {
                Panel {
                    Text(
                        "Aucun swing pour l'instant. Pose le téléphone derrière toi, face à la cible, à 2–3 m, " +
                            "à hauteur de hanche : chaque swing est enregistré tout seul au bruit de l'impact.",
                        color = Muted, fontSize = 15.sp,
                    )
                }
            }
        }
        items(clips, key = { it.id }) { c -> ClipRow(c, store, version, progress[c.id], onOpenClip) }

        item { SectionTitle("Réglages") }
        item { SettingsPanel(settings) }
        item {
            TextButton(onClick = onDiagnostic) { Text("Diagnostic caméra") }
        }
    }
}

private data class Summary(val line: String, val sub: String)

@Composable
private fun ClipRow(c: ClipMeta, store: ClipStore, version: Int, p: AnalysisQueue.Progress?, onOpen: (String) -> Unit) {
    val thumb by produceState<ImageBitmap?>(null, c.id, version) {
        value = withContext(Dispatchers.IO) {
            store.thumb(c.id).takeIf { it.exists() }?.let { f ->
                BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = 2 })?.asImageBitmap()
            }
        }
    }
    val summary by produceState<Summary?>(null, c.id, version) {
        value = withContext(Dispatchers.IO) {
            val a = store.analysis(c.id) ?: return@withContext null
            val fl = a.flight
            when {
                a.status == "error" -> Summary("Analyse impossible", a.message)
                fl != null -> Summary(
                    "≈ ${fl.carryM.roundToInt()} m · balle ${(fl.ballSpeed * 3.6).roundToInt()} km/h",
                    a.metrics.firstOrNull { it.label == "Tempo" }?.let { "Tempo ${it.value}" } ?: "",
                )
                else -> Summary(a.message.ifEmpty { "Corps analysé" }, a.metrics.firstOrNull()?.let { "${it.label} ${it.value}" } ?: "")
            }
        }
    }
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth().clickable { onOpen(c.id) },
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(64.dp, 96.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF2C2C2E)),
                contentAlignment = Alignment.Center,
            ) {
                thumb?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    ?: Text("⛳", fontSize = 24.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("${c.club.label} · ${c.title}", fontWeight = FontWeight.SemiBold)
                Text(
                    String.format(Locale.FRANCE, "%d im/s · %,.1f s", c.fps, (c.ptsUs.lastOrNull() ?: 0) / 1e6),
                    color = Muted, fontSize = 13.sp,
                )
                when {
                    p != null -> {
                        Text(p.step, color = Muted, fontSize = 13.sp)
                        LinearProgressIndicator(progress = { p.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                    }
                    summary != null -> {
                        Text(summary!!.line, color = Green, fontSize = 14.sp)
                        if (summary!!.sub.isNotEmpty()) Text(summary!!.sub, color = Muted, fontSize = 13.sp)
                    }
                    else -> Text("Pas encore analysé", color = Muted, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun SettingsPanel(s: Settings) {
    var left by remember { mutableStateOf(s.leftHanded) }
    var fullHd by remember { mutableStateOf(s.fullHd) }
    var fps by remember { mutableStateOf(s.fps) }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Gaucher")
                Text("Inverse le sens pour l'analyse du corps", color = Muted, fontSize = 13.sp)
            }
            Switch(checked = left, onCheckedChange = { left = it; s.leftHanded = it })
        }
        Spacer(Modifier.height(12.dp))
        Text("Définition")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = fullHd, onClick = { fullHd = true; s.fullHd = true }, label = { Text("1080p") })
            FilterChip(selected = !fullHd, onClick = { fullHd = false; s.fullHd = false }, label = { Text("720p") })
        }
        Spacer(Modifier.height(8.dp))
        Text("Cadence")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(240, 120).forEach { v ->
                FilterChip(selected = fps == v, onClick = { fps = v; s.fps = v }, label = { Text("$v im/s") })
            }
        }
        Text(
            "240 im/s en 1080p : le plus d'images pour suivre la balle. Passe en 720p si le téléphone chauffe.",
            color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun SectionTitle(text: String) =
    Text(text.uppercase(), color = Muted, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp, top = 12.dp))

@Composable
private fun Panel(content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) { Column(Modifier.padding(16.dp)) { content() } }
}
