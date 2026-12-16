package app.swinggolf.ui

import android.graphics.BitmapFactory
import android.text.format.DateUtils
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import app.swinggolf.data.Analysis
import app.swinggolf.data.ClipMeta
import app.swinggolf.data.ClipStore
import app.swinggolf.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onCapture: () -> Unit, onOpenClip: (String) -> Unit, onDiagnostic: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { ClipStore.get(ctx) }
    val clips by store.clips.collectAsStateWithLifecycle()
    val progress by AnalysisQueue.progress.collectAsStateWithLifecycle()
    val version by store.version.collectAsStateWithLifecycle()
    var showSettings by remember { mutableStateOf(false) }

    // Swings regroupés par jour, du plus récent au plus ancien.
    val byDay = remember(clips) { clips.groupBy { dayLabel(it.createdMs) }.toList() }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(span = { GridItemSpan(2) }) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Swing Golf", fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (clips.isEmpty()) "Ton coach de practice" else "${clips.size} swing${if (clips.size > 1) "s" else ""} enregistré${if (clips.size > 1) "s" else ""}",
                        color = Muted, fontSize = 15.sp,
                    )
                }
                RoundButton("⚙", onClick = { showSettings = true }, background = Surface1)
            }
        }
        item(span = { GridItemSpan(2) }) {
            Column(Modifier.padding(top = 8.dp, bottom = 4.dp)) {
                BigButton("●  Filmer des swings", onClick = onCapture)
            }
        }

        if (clips.isEmpty()) {
            item(span = { GridItemSpan(2) }) { EmptyState() }
        }
        for ((day, list) in byDay) {
            item(span = { GridItemSpan(2) }) { SectionLabel(day, Modifier.padding(top = 4.dp)) }
            items(list, key = { it.id }) { c -> ClipTile(c, store, version, progress[c.id], onOpenClip) }
        }
    }

    if (showSettings) {
        ModalBottomSheet(
            onDismissRequest = { showSettings = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Surface1,
        ) {
            SettingsSheet(Settings(ctx), onDiagnostic = { showSettings = false; onDiagnostic() })
        }
    }
}

private fun dayLabel(ms: Long): String = when {
    DateUtils.isToday(ms) -> "Aujourd'hui"
    DateUtils.isToday(ms + DateUtils.DAY_IN_MILLIS) -> "Hier"
    else -> SimpleDateFormat("EEEE d MMMM", Locale.FRANCE).format(Date(ms))
}

@Composable
private fun EmptyState() {
    Panel(Modifier.padding(top = 12.dp), padding = 20.dp) {
        Text("⛳", fontSize = 40.sp)
        Spacer(Modifier.height(8.dp))
        Text("Prêt pour ton premier swing", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        listOf(
            "Pose le téléphone sur un support, derrière toi, face à la cible.",
            "À 2–3 m de la balle, à hauteur de hanche, tout ton corps dans le cadre.",
            "Tape : chaque swing est enregistré tout seul au bruit de l'impact.",
        ).forEachIndexed { i, s ->
            Row(Modifier.padding(vertical = 4.dp)) {
                Text("${i + 1}", color = Green, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
                Text(s, color = Muted, fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun ClipTile(c: ClipMeta, store: ClipStore, version: Int, p: AnalysisQueue.Progress?, onOpen: (String) -> Unit) {
    val thumb by produceState<ImageBitmap?>(null, c.id, version) {
        value = withContext(Dispatchers.IO) {
            store.thumb(c.id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() }
        }
    }
    val analysis by produceState<Analysis?>(null, c.id, version) {
        value = withContext(Dispatchers.IO) { store.analysis(c.id) }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(3f / 4)
            .clip(RoundedCornerShape(20.dp))
            .background(Surface1)
            .clickable { onOpen(c.id) },
    ) {
        thumb?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            ?: Text("⛳", fontSize = 32.sp, modifier = Modifier.align(Alignment.Center))
        Box(Modifier.fillMaxSize().background(BottomScrim))

        Pill(c.club.label, Modifier.align(Alignment.TopStart).padding(8.dp), color = GlassBg)

        Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
            val fl = analysis?.flight
            when {
                p != null -> {
                    Text(p.step, color = Color.White, fontSize = 13.sp)
                    LinearProgressIndicator(
                        progress = { p.fraction },
                        color = Green,
                        trackColor = Color(0x33FFFFFF),
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                }
                fl != null -> {
                    Text("${fl.carryM.roundToInt()} m", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text("${(fl.ballSpeed * 3.6).roundToInt()} km/h", color = Color(0xCCFFFFFF), fontSize = 13.sp)
                }
                analysis?.status == "no_ball" -> Text("Balle non trouvée", color = Orange, fontSize = 13.sp)
                analysis?.status == "error" -> Text("Analyse impossible", color = Red, fontSize = 13.sp)
                analysis == null -> Text("Pas analysé", color = Muted, fontSize = 13.sp)
            }
            val tempo = analysis?.metrics?.firstOrNull { it.label == "Tempo" }
            Text(
                SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date(c.createdMs)) + (tempo?.let { " · tempo ${it.value}" } ?: ""),
                color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun SettingsSheet(s: Settings, onDiagnostic: () -> Unit) {
    var left by remember { mutableStateOf(s.leftHanded) }
    var fullHd by remember { mutableStateOf(s.fullHd) }
    var fps by remember { mutableStateOf(s.fps) }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 16.dp)
            .navigationBarsPadding(),
    ) {
        Text("Réglages", fontSize = 22.sp, fontWeight = FontWeight.Bold)

        SectionLabel("Golfeur")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Gaucher")
                Text("Inverse le sens pour l'analyse du corps", color = Muted, fontSize = 13.sp)
            }
            Switch(
                checked = left,
                onCheckedChange = { left = it; s.leftHanded = it },
                colors = SwitchDefaults.colors(checkedTrackColor = Green),
            )
        }

        SectionLabel("Vidéo")
        Text("Définition", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
        OldSegmented(listOf("1080p", "720p"), if (fullHd) 0 else 1, { fullHd = it == 0; s.fullHd = fullHd })
        Spacer(Modifier.height(12.dp))
        Text("Cadence", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
        OldSegmented(listOf("240 im/s", "120 im/s"), if (fps == 240) 0 else 1, { fps = if (it == 0) 240 else 120; s.fps = fps })
        Text(
            "240 im/s en 1080p donne le plus d'images pour suivre la balle. Passe en 720p si le téléphone chauffe.",
            color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp),
        )

        SectionLabel("Outils")
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Surface2)
                .clickable(onClick = onDiagnostic)
                .padding(14.dp),
        ) {
            Text("Diagnostic caméra  ›")
        }
    }
}
