package app.swinggolf.ui

import android.graphics.Color as AndroidColor
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.swinggolf.analysis.AnalysisQueue
import app.swinggolf.data.Analysis
import app.swinggolf.data.BallPoint
import app.swinggolf.data.Club
import app.swinggolf.data.ClipMeta
import app.swinggolf.data.ClipStore
import app.swinggolf.data.Flight
import app.swinggolf.data.Grade
import app.swinggolf.data.Metric
import app.swinggolf.data.PoseFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val Yellow = Color(0xFFFFD60A)

private val Speeds = listOf("1/8" to 0.125f, "1/4" to 0.25f, "1/2" to 0.5f, "×1" to 1f)
private const val DEFAULT_SPEED = 0.25f

private val Phases = listOf("address" to "Adresse", "top" to "Sommet", "impact" to "Impact", "finish" to "Finish")

/** Segments du squelette (indices des points MediaPipe Pose). */
private val Bones = listOf(
    11 to 12, 11 to 13, 13 to 15, 12 to 14, 14 to 16,
    11 to 23, 12 to 24, 23 to 24,
    23 to 25, 25 to 27, 24 to 26, 26 to 28,
)
private val Joints = listOf(0) + (11..16) + (23..28)

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(clipId: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { ClipStore.get(ctx) }
    var meta by remember { mutableStateOf(store.get(clipId)) }
    BackHandler(onBack = onBack)

    val m = meta
    if (m == null || m.frameCount == 0) {
        Column(
            Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp),
        ) {
            TextButton(onClick = onBack) { Text("‹ Retour") }
            Text("Ce clip n'existe plus.", color = Muted)
        }
        return
    }

    val scope = rememberCoroutineScope()
    val version by store.version.collectAsStateWithLifecycle()
    val progressMap by AnalysisQueue.progress.collectAsStateWithLifecycle()
    val progress = progressMap[clipId]

    // L'analyse (avec les points du corps) peut peser plusieurs centaines de Ko : lecture hors du thread principal.
    var analysis by remember { mutableStateOf<Analysis?>(null) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(version) {
        analysis = withContext(Dispatchers.IO) { store.analysis(clipId) }
        loaded = true
    }

    val player = remember {
        ExoPlayer.Builder(ctx).build().apply {
            setSeekParameters(SeekParameters.EXACT)
            repeatMode = Player.REPEAT_MODE_ONE
            setPlaybackSpeed(DEFAULT_SPEED)
            setMediaItem(MediaItem.fromUri(store.video(clipId).toURI().toString()))
            prepare()
        }
    }
    var playing by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(DEFAULT_SPEED) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                playing = playWhenReady
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    // Position lue à chaque image tant que l'écran est visible ; mise en pause en arrière-plan.
    var posMs by remember { mutableLongStateOf(0L) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(player, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                withFrameNanos { }
                posMs = player.currentPosition
            }
        }
    }
    LifecycleStartEffect(player) { onStopOrDispose { player.pause() } }

    // Après un seekTo(ms arrondi vers le bas), ExoPlayer affiche la première image dont le pts ≥ position :
    // c'est la dernière image avant position + 1 ms.
    val frame = m.indexAtUs(posMs * 1000 + 999)
    val last = m.frameCount - 1

    fun seekToFrame(i: Int) {
        player.pause()
        player.seekTo(m.ptsUs[i.coerceIn(0, last)] / 1000)
    }

    fun updateMeta(newMeta: ClipMeta) {
        meta = newMeta
        scope.launch {
            withContext(Dispatchers.IO) { store.saveMeta(newMeta) }
            AnalysisQueue.enqueue(ctx, clipId)
        }
    }

    var showTrace by remember { mutableStateOf(true) }
    var showBody by remember { mutableStateOf(true) }
    var tapMode by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    BackHandler(enabled = tapMode) { tapMode = false }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        val aspect = m.displayW.toFloat() / m.displayH
        val videoHeight = min(maxWidth / aspect, maxHeight * 0.45f)

        Column(Modifier.fillMaxSize()) {
            // --- Barre du haut ---
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 16.dp)) {
                TextButton(onClick = onBack) { Text("‹ Retour", fontSize = 16.sp) }
                Text(m.title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                Text(m.club.label, color = Muted, fontSize = 15.sp)
            }

            // --- Vidéo et dessin superposé ---
            Box(Modifier.fillMaxWidth().height(videoHeight).background(Color.Black)) {
                AndroidView(
                    factory = { c ->
                        PlayerView(c).apply {
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            setShutterBackgroundColor(AndroidColor.BLACK)
                            setBackgroundColor(AndroidColor.BLACK)
                            this.player = player
                        }
                    },
                    modifier = Modifier.matchParentSize(),
                )
                val onBallTap by rememberUpdatedState { x: Double, y: Double ->
                    updateMeta(m.copy(ballHint = x to y))
                    tapMode = false
                }
                Canvas(
                    Modifier
                        .matchParentSize()
                        .pointerInput(tapMode, aspect) {
                            if (!tapMode) return@pointerInput
                            detectTapGestures { p ->
                                val r = fitRect(size.width.toFloat(), size.height.toFloat(), aspect)
                                if (r.contains(p)) {
                                    onBallTap(((p.x - r.left) / r.width).toDouble(), ((p.y - r.top) / r.height).toDouble())
                                }
                            }
                        },
                ) {
                    val a = analysis ?: return@Canvas
                    val r = fitRect(size.width, size.height, aspect)
                    if (showBody) {
                        // Les points du corps ne sont calculés qu'une image sur deux : on tolère un petit écart.
                        a.poseAt(frame)?.takeIf { abs(it.i - frame) <= 6 }?.let { drawSkeleton(it, r) }
                    }
                    if (showTrace) drawTracer(a, m, frame, playing, r)
                }
                if (tapMode) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(8.dp)
                            .background(Color.Black.copy(alpha = .7f), RoundedCornerShape(14.dp))
                            .padding(start = 12.dp),
                    ) {
                        Text("Touche la balle sur l'image (avant le swing)", fontSize = 14.sp)
                        TextButton(onClick = { tapMode = false }) { Text("Annuler") }
                    }
                }
            }

            // --- Commandes ---
            Column(Modifier.padding(horizontal = 12.dp)) {
                Text(
                    "Image ${frame + 1} / ${m.frameCount} · ${"%.3f".format(Locale.FRANCE, m.ptsUs[frame] / 1e6)} s",
                    color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp, start = 4.dp),
                )
                Slider(
                    value = frame.toFloat(),
                    onValueChange = { seekToFrame(it.roundToInt()) },
                    valueRange = 0f..max(last, 1).toFloat(),
                )
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TextButton(onClick = { seekToFrame(frame - 10) }) { Text("◀◀") }
                    TextButton(onClick = { seekToFrame(frame - 1) }) { Text("◀ 1") }
                    Button(onClick = { if (playing) player.pause() else player.play() }) {
                        // ︎ : forme texte, pas emoji
                        Text(if (playing) "❚❚" else "▶︎", fontSize = 18.sp)
                    }
                    TextButton(onClick = { seekToFrame(frame + 1) }) { Text("1 ▶") }
                    TextButton(onClick = { seekToFrame(frame + 10) }) { Text("▶▶") }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    Speeds.forEach { (label, s) ->
                        FilterChip(
                            selected = speed == s,
                            onClick = { speed = s; player.setPlaybackSpeed(s) },
                            label = { Text(label) },
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    analysis?.let { a ->
                        Phases.forEach { (key, label) ->
                            val i = a.phases[key] ?: if (key == "impact") a.impactIndex else null
                            if (i != null) {
                                FilterChip(selected = false, onClick = { seekToFrame(i) }, label = { Text(label) })
                            }
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    FilterChip(selected = showTrace, onClick = { showTrace = !showTrace }, label = { Text("Tracé") })
                    FilterChip(selected = showBody, onClick = { showBody = !showBody }, label = { Text("Corps") })
                }
            }

            // --- Résultats ---
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                progress?.let { p ->
                    item {
                        Section {
                            Text(p.step, fontSize = 15.sp)
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(progress = { p.fraction }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
                val a = analysis
                if (a == null && loaded && progress == null) {
                    item {
                        Button(onClick = { AnalysisQueue.enqueue(ctx, clipId) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Analyser")
                        }
                    }
                }

                item {
                    Section {
                        Text("Balle", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                        Spacer(Modifier.height(8.dp))
                        a?.let { BallResult(it) }
                        Spacer(Modifier.height(10.dp))
                        Text("Club", color = Muted, fontSize = 13.sp)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        ) {
                            Club.entries.forEach { c ->
                                FilterChip(
                                    selected = m.club == c,
                                    onClick = { if (m.club != c) updateMeta(m.copy(club = c)) },
                                    label = { Text(c.label) },
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = {
                                // La balle n'est visible qu'avant le swing : on revient à l'adresse.
                                seekToFrame(a?.phases?.get("address") ?: 0)
                                tapMode = true
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Indiquer la balle") }
                    }
                }

                if (a != null && a.metrics.isNotEmpty()) {
                    item {
                        Section {
                            Text("Corps", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                            Spacer(Modifier.height(6.dp))
                            a.metrics.forEach { MetricRow(it) }
                        }
                    }
                }

                item {
                    TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Supprimer", color = Red)
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Supprimer ce swing ?") },
            text = { Text("La vidéo et son analyse seront effacées.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    player.stop()
                    scope.launch {
                        withContext(Dispatchers.IO) { store.delete(clipId) }
                        onBack()
                    }
                }) { Text("Supprimer", color = Red) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun BallResult(a: Analysis) {
    val f = a.flight
    when {
        f != null -> FlightTiles(f)
        a.status == "no_ball" -> {
            Text("Balle non trouvée", color = Orange, fontWeight = FontWeight.SemiBold)
            Text(
                "Utilise « Indiquer la balle » pour la montrer sur l'image : l'analyse sera relancée.",
                color = Muted, fontSize = 13.sp,
            )
        }
        a.message.isNotEmpty() -> Text(a.message, color = if (a.ok) Muted else Red, fontSize = 14.sp)
    }
}

@Composable
private fun FlightTiles(f: Flight) {
    val dir = when {
        abs(f.dirDeg) < 1 -> "droit"
        f.dirDeg > 0 -> "${abs(f.dirDeg).roundToInt()}° à droite"
        else -> "${abs(f.dirDeg).roundToInt()}° à gauche"
    }
    // Vitesses stockées en m/s.
    val tiles = listOf(
        "Carry" to "≈ ${f.carryM.roundToInt()} m",
        "Balle" to "${(f.ballSpeed * 3.6).roundToInt()} km/h",
        "Club" to "≈ ${(f.clubSpeed * 3.6).roundToInt()} km/h",
        "Départ" to "${f.launchDeg.roundToInt()}°",
        "Direction" to dir,
        "Hauteur max" to "${f.apexM.roundToInt()} m",
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, value) ->
                    Column(
                        Modifier
                            .weight(1f)
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(label, color = Muted, fontSize = 13.sp)
                        Text(value, fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
                    }
                }
            }
        }
        if (!f.measured) {
            Text(
                "⚠️ Valeurs typiques pour ce club : la balle n'a pas pu être mesurée assez longtemps",
                color = Orange, fontSize = 13.sp,
            )
        }
        Text(
            "La direction de départ reflète surtout l'orientation de la face du club à l'impact " +
                "(si le téléphone visait bien la cible).",
            color = Muted, fontSize = 13.sp,
        )
    }
}

@Composable
private fun MetricRow(mt: Metric) {
    val (icon, color) = when (mt.grade) {
        Grade.OK -> "✅" to Green
        Grade.WARN -> "⚠️" to Orange
        Grade.BAD -> "❌" to Red
        Grade.INFO -> "ℹ️" to Muted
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
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(mt.label, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Text(mt.value, color = color, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
            if (mt.detail.isNotEmpty()) Text(mt.detail, color = Muted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun Section(content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) { Column(Modifier.padding(16.dp)) { content() } }
}

/** Rectangle occupé par l'image (mode FIT, centrée) dans une zone w × h. */
private fun fitRect(w: Float, h: Float, aspect: Float): Rect {
    val cw = min(w, h * aspect)
    val ch = cw / aspect
    return Rect(Offset((w - cw) / 2, (h - ch) / 2), Size(cw, ch))
}

private fun Rect.at(x: Double, y: Double) = Offset(left + x.toFloat() * width, top + y.toFloat() * height)

private fun DrawScope.glowLine(points: List<Offset>, color: Color) {
    if (points.size < 2) return
    val path = Path().apply {
        moveTo(points[0].x, points[0].y)
        for (k in 1 until points.size) lineTo(points[k].x, points[k].y)
    }
    drawPath(path, color.copy(alpha = .3f), style = Stroke(9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, color, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/**
 * Tracé de la balle : points vus jusqu'à l'image courante (orange), puis vol prédit (jaune)
 * dévoilé progressivement pendant la lecture, sur 1,5 s au plus (ou jusqu'à la fin du clip).
 */
private fun DrawScope.drawTracer(a: Analysis, m: ClipMeta, frame: Int, playing: Boolean, r: Rect) {
    val impact = a.impactIndex
    val rest = a.ballRest
    if (rest != null && frame < (impact ?: Int.MAX_VALUE)) {
        val dPx = (rest.d / m.displayW * r.width).toFloat()
        drawCircle(Color.White, max(dPx * .8f, 6.dp.toPx()), r.at(rest.x, rest.y), style = Stroke(2.dp.toPx()))
    }

    val seen = a.track.filter { it.i <= frame }
    // On part de la position au repos pour que le tracé démarre bien de la balle.
    val anchored = if (rest != null && impact != null && frame >= impact) listOf(rest) + seen else seen
    glowLine(anchored.map { r.at(it.x, it.y) }, Orange)
    seen.lastOrNull()?.let { drawCircle(Orange, 3.dp.toPx(), r.at(it.x, it.y)) }

    val origin: BallPoint = a.track.lastOrNull() ?: rest?.takeIf { impact != null } ?: return
    if (frame <= origin.i || a.tracer.isEmpty()) return
    val spanUs = min(1_500_000L, m.ptsUs.last() - m.ptsUs[origin.i])
    val reveal = if (!playing || spanUs <= 0) 1f
    else ((m.ptsUs[frame] - m.ptsUs[origin.i]).toFloat() / spanUs).coerceIn(0f, 1f)
    val count = ceil(reveal * a.tracer.size).toInt()
    glowLine(listOf(r.at(origin.x, origin.y)) + a.tracer.take(count).map { r.at(it.first, it.second) }, Yellow)
}

private fun DrawScope.drawSkeleton(p: PoseFrame, r: Rect) {
    if (p.lm.size < 33 * 3) return
    fun ok(k: Int) = p.vis(k) >= 0.3f
    fun pt(k: Int) = Offset(r.left + p.x(k) * r.width, r.top + p.y(k) * r.height)
    val bone = Color.White.copy(alpha = .85f)
    val stroke = 3.dp.toPx()
    for ((i, j) in Bones) if (ok(i) && ok(j)) drawLine(bone, pt(i), pt(j), stroke, StrokeCap.Round)
    if (ok(0) && ok(11) && ok(12)) drawLine(bone, pt(0), (pt(11) + pt(12)) / 2f, stroke, StrokeCap.Round)
    for (k in Joints) if (ok(k)) drawCircle(Green, 4.dp.toPx(), pt(k))
}
