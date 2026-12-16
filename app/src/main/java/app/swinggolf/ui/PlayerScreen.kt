package app.swinggolf.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.swinggolf.analysis.AnalysisQueue
import app.swinggolf.data.Analysis
import app.swinggolf.data.ClipMeta
import app.swinggolf.data.ClipStore
import app.swinggolf.data.Club
import app.swinggolf.data.DrawKind
import app.swinggolf.data.Drawing
import app.swinggolf.data.Drawings
import app.swinggolf.data.Grade
import app.swinggolf.ui.review.ClipVideo
import app.swinggolf.ui.review.DrawState
import app.swinggolf.ui.review.DrawingRow
import app.swinggolf.ui.review.DrawingSheet
import app.swinggolf.ui.review.GlassIcon
import app.swinggolf.ui.review.GlassToggle
import app.swinggolf.ui.review.MeasureSkeleton
import app.swinggolf.ui.review.MetricLine
import app.swinggolf.ui.review.Speeds
import app.swinggolf.ui.review.Timeline
import app.swinggolf.ui.review.TimelineMark
import app.swinggolf.ui.review.Transport
import app.swinggolf.ui.review.drawBallTrack
import app.swinggolf.ui.review.drawSkeleton
import app.swinggolf.ui.review.drawUserDrawings
import app.swinggolf.ui.review.drawingGestures
import app.swinggolf.ui.review.phaseFrames
import app.swinggolf.ui.review.rememberFramePlayer
import app.swinggolf.ui.review.shareClip
import app.swinggolf.ui.review.timing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Part maximale de l'écran prise par la vidéo : le bas clair reste utilisable (timeline, mesures). */
private const val VIDEO_SHARE = 0.58f

/** Revue du swing (DESIGN.md §4.2). */
@Composable
fun PlayerScreen(clipId: String, onBack: () -> Unit, onCompare: (String) -> Unit = {}) {
    KeepScreenOn()
    val ctx = LocalContext.current
    val store = remember { ClipStore.get(ctx) }
    var meta by remember { mutableStateOf(store.get(clipId)) }
    BackHandler(onBack = onBack)

    val m = meta
    if (m == null || m.frameCount == 0) {
        MissingClip(onBack)
        return
    }
    Review(m, store, onMetaChange = { meta = it }, onBack = onBack, onCompare = onCompare)
}

@Composable
private fun MissingClip(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Ui.Bg).statusBarsPadding().padding(Space.s16)) {
        IconAction(Lucide.ChevronLeft, "Retour", onBack, tint = Ui.Ink)
        Column(Modifier.padding(horizontal = Space.s8, vertical = Space.s32), verticalArrangement = Arrangement.spacedBy(Space.s16)) {
            Text("Cette prise n'existe plus : elle a été supprimée ou son fichier est illisible.", color = Ui.Ink, style = Typo.body)
            TextAction("Retour", onBack)
        }
    }
}

@Composable
private fun Review(
    m: ClipMeta,
    store: ClipStore,
    onMetaChange: (ClipMeta) -> Unit,
    onBack: () -> Unit,
    onCompare: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val id = m.id
    val scope = rememberCoroutineScope()
    val version by store.version.collectAsStateWithLifecycle()
    val progressMap by AnalysisQueue.progress.collectAsStateWithLifecycle()
    val progress = progressMap[id]

    // L'analyse (avec les points du corps) peut peser plusieurs centaines de Ko : lecture hors du thread principal.
    var analysis by remember { mutableStateOf<Analysis?>(null) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(version) {
        analysis = withContext(Dispatchers.IO) { store.analysis(id) }
        loaded = true
    }

    val draw = remember { DrawState(emptyList()) }
    LaunchedEffect(id) { draw.items = withContext(Dispatchers.IO) { Drawings.load(store, id) } }
    fun saveDrawings(list: List<Drawing>) {
        scope.launch(Dispatchers.IO) { Drawings.save(store, id, list) }
    }

    val player = rememberFramePlayer(m, store.video(id))
    val backdrop = remember { GlassBackdrop() }

    var showTrace by remember { mutableStateOf(true) }
    var showBody by remember { mutableStateOf(true) }
    var hintMode by remember { mutableStateOf(false) }
    var drawMode by remember { mutableStateOf(false) }
    var moreOpen by remember { mutableStateOf(false) }

    // Le dernier BackHandler actif l'emporte : mode balle, puis dessin, puis retour.
    BackHandler(enabled = drawMode) {
        drawMode = false
        draw.pending = null
    }
    BackHandler(enabled = hintMode) { hintMode = false }

    fun updateMeta(newMeta: ClipMeta) {
        onMetaChange(newMeta)
        scope.launch {
            withContext(Dispatchers.IO) { store.saveMeta(newMeta) }
            AnalysisQueue.enqueue(ctx, id)
        }
    }

    fun startHint() {
        // La balle n'est visible qu'avant le swing : on revient à l'adresse.
        player.seekToFrame(analysis?.phases?.get("address") ?: 0)
        moreOpen = false
        drawMode = false
        hintMode = true
    }

    val a = analysis
    val frame = player.frame
    val aspect = m.displayW.toFloat() / m.displayH
    val hasTrack = a != null && (a.track.isNotEmpty() || a.ballRest != null)
    val hasBody = a != null && a.pose.isNotEmpty()

    // Toute la page défile : vidéo, lecture, mesures. En dessin ou en pointage de balle,
    // on remonte en haut pour voir l'image ; les gestes sur l'image dessinent sans faire défiler.
    val page = rememberScrollState()
    LaunchedEffect(drawMode, hintMode) { if (drawMode || hintMode) page.animateScrollTo(0) }

    BoxWithConstraints(Modifier.fillMaxSize().background(Ui.Bg)) {
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val areaH = min(maxHeight * VIDEO_SHARE, top + maxWidth / aspect)
        Column(Modifier.fillMaxSize().verticalScroll(page)) {
            // ---------------------------------------------------------------- Vidéo
            CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
                Box(Modifier.fillMaxWidth().height(areaH).background(Ui.VideoBg)) {
                    BoxWithConstraints(Modifier.fillMaxSize().padding(top = top), contentAlignment = Alignment.Center) {
                        val vw = min(maxWidth, maxHeight * aspect)
                        Box(Modifier.size(vw, vw / aspect)) {
                            ClipVideo(player, backdrop, Modifier.fillMaxSize())
                            Canvas(
                                Modifier
                                    .fillMaxSize()
                                    .pointerInput(drawMode, hintMode) {
                                        when {
                                            hintMode -> detectTapGestures { p ->
                                                val hint = (p.x / size.width).toDouble() to (p.y / size.height).toDouble()
                                                hintMode = false
                                                updateMeta(m.copy(ballHint = hint))
                                            }
                                            drawMode -> drawingGestures(draw, ::saveDrawings)
                                        }
                                    },
                            ) {
                                if (a != null) {
                                    if (showBody && hasBody) drawSkeleton(a, frame)
                                    if (showTrace && hasTrack) drawBallTrack(a, m, frame, player.playing)
                                }
                                drawUserDrawings(draw.items, draw.selected, draw.pending)
                            }
                        }
                    }

                    // Haut : retour, plus ; en mode balle, la consigne à la place.
                    if (hintMode) {
                        GlassSurface(
                            Modifier.fillMaxWidth().padding(top = top).padding(Space.s16),
                            cornerRadius = 12.dp,
                        ) {
                            Row(
                                Modifier.padding(start = Space.s16, end = Space.s8),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "Touchez la balle sur l'image, avant le swing.",
                                    Modifier.weight(1f).padding(vertical = Space.s8),
                                    color = Ui.OnVideo, style = Typo.body,
                                )
                                TextAction("Annuler", { hintMode = false }, color = Ui.OnVideo)
                            }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth().padding(top = top).padding(Space.s16)) {
                            GlassIcon(Lucide.ChevronLeft, "Retour", onBack)
                            Box(Modifier.weight(1f))
                            GlassIcon(Lucide.EllipsisVertical, "Plus d'actions", { moreOpen = true })
                        }
                        Row(
                            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(Space.s16),
                            horizontalArrangement = Arrangement.spacedBy(Space.s8),
                        ) {
                            if (hasTrack) GlassToggle("Tracé", showTrace, { showTrace = it }, "Afficher le tracé de la balle")
                            if (hasBody) GlassToggle("Corps", showBody, { showBody = it }, "Afficher le squelette")
                            Box(Modifier.weight(1f))
                            if (drawMode) {
                                GlassIcon(Lucide.X, "Fermer le dessin", { drawMode = false; draw.pending = null })
                            } else {
                                GlassIcon(Lucide.PencilRuler, "Dessiner sur l'image", { player.pause(); drawMode = true })
                            }
                        }
                    }
                }
            }

            // ---------------------------------------------------------------- Lecture
            val phases = a?.phaseFrames().orEmpty()
            val last = player.last.coerceAtLeast(1)
            Column(Modifier.fillMaxWidth().padding(horizontal = Space.s24).padding(top = Space.s8)) {
                Timeline(
                    fraction = frame.toFloat() / last,
                    marks = phases.map { (p, i) -> TimelineMark(p.label, i.toFloat() / last) },
                    current = phases.indexOfFirst { it.second == frame },
                    onSeek = { f -> player.seekToFrame((f * last).roundToInt()) },
                    state = "image ${frame + 1} sur ${m.frameCount}",
                )
                Box(Modifier.height(Space.s8))
                Transport(
                    playing = player.playing,
                    onToggle = player::toggle,
                    onStep = { player.seekToFrame(frame + it) },
                    speedIndex = Speeds.indexOf(player.speed),
                    onSpeed = { player.setSpeedValue(Speeds[it]) },
                ) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        Text("${fmt(m.ptsUs[frame] / 1e6, 3)} s", color = Ui.Ink, style = Typo.tabular(Typo.body))
                        Text("image ${frame + 1} / ${m.frameCount}", color = Ui.Ink3, style = Typo.tabular(Typo.body))
                    }
                }
            }

            // ---------------------------------------------------------------- Mesures ou outils de dessin
            if (drawMode) {
                DrawingSheet(
                    draw, m.displayW, m.displayH,
                    onClose = { drawMode = false; draw.pending = null },
                    onCommit = ::saveDrawings,
                    modifier = Modifier
                        .padding(top = Space.s16)
                        .navigationBarsPadding(),
                )
            } else {
                Column(
                    Modifier
                        .padding(top = Space.s16)
                        .padding(horizontal = Space.s24)
                        .padding(top = Space.s8, bottom = Space.s32)
                        .navigationBarsPadding(),
                ) {
                    Measures(
                        m, a, loaded, progress, draw,
                        onAnalyse = { AnalysisQueue.enqueue(ctx, id) },
                        onHint = ::startHint,
                        onDeleteDrawing = { d ->
                            draw.items = draw.items.filter { it.id != d.id }
                            if (draw.selected == d.id) draw.selected = null
                            saveDrawings(draw.items)
                        },
                    )
                    Box(Modifier.height(Space.s32))
                    Actions(
                        onCompare = { player.pause(); onCompare(id) },
                        onShare = { shareClip(ctx, store.video(id)) },
                        onDelete = {
                            player.pause()
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    store.delete(id)
                                    Drawings.delete(store, id)
                                }
                                onBack()
                            }
                        },
                    )
                }
            }
        }
        // Bande video-bg sous la barre d'état : ses icônes restent claires quand la vidéo est sortie de l'écran.
        Box(Modifier.fillMaxWidth().height(top).background(Ui.VideoBg))
    }

    if (moreOpen) {
        AppSheet("${m.club.label} · ${m.title}", onDismiss = { moreOpen = false }) {
            MoreActions(
                m = m,
                analysing = progress != null,
                onHint = ::startHint,
                onReanalyse = {
                    moreOpen = false
                    AnalysisQueue.enqueue(ctx, id)
                },
                onClub = { c -> if (c != m.club) updateMeta(m.copy(club = c)) },
            )
        }
    }
}

// -------------------------------------------------------------------- Mesures

@Composable
private fun Measures(
    m: ClipMeta,
    a: Analysis?,
    loaded: Boolean,
    progress: AnalysisQueue.Progress?,
    draw: DrawState,
    onAnalyse: () -> Unit,
    onHint: () -> Unit,
    onDeleteDrawing: (Drawing) -> Unit,
) {
    when {
        progress != null -> {
            Text(
                "${progress.step} ${(progress.fraction * 100).roundToInt()} %",
                color = Ui.Ink2, style = Typo.tabular(Typo.body),
            )
            MeasureSkeleton()
            HLine()
            MeasureSkeleton()
            HLine()
            MeasureSkeleton(big = false)
        }
        !loaded -> {
            MeasureSkeleton()
            HLine()
            MeasureSkeleton()
        }
        a == null -> {
            Text("Cette prise n'est pas encore analysée.", color = Ui.Ink, style = Typo.body)
            TextAction("Analyser", onAnalyse, Modifier.offset(x = -Space.s8))
        }
        a.status == "error" -> {
            Text("Analyse impossible : ${a.message.ifBlank { "erreur inconnue" }}.", color = Ui.Ink, style = Typo.body)
            Text(
                "Relancez l'analyse. Si l'erreur revient, enregistrez une nouvelle prise.",
                Modifier.padding(top = Space.s8), color = Ui.Ink2, style = Typo.body,
            )
            TextAction("Réanalyser", onAnalyse, Modifier.offset(x = -Space.s8))
        }
        else -> AnalysisMeasures(m, a, onHint)
    }

    // Angles dessinés : toujours affichés, même pendant l'analyse.
    val measured = draw.items.filter { it.kind != DrawKind.CIRCLE }
    if (measured.isNotEmpty()) {
        Box(Modifier.height(Space.s32))
        Label("Dessins")
        Box(Modifier.height(Space.s8))
        HLine()
        for (d in measured) {
            DrawingRow(
                d, draw.items, m.displayW, m.displayH,
                selected = d.id == draw.selected,
                onSelect = { draw.selected = if (draw.selected == d.id) null else d.id },
                onDelete = { onDeleteDrawing(d) },
            )
            HLine()
        }
    }
}

@Composable
private fun AnalysisMeasures(m: ClipMeta, a: Analysis, onHint: () -> Unit) {
    val t = a.timing(m)
    if (t != null) {
        val tempoMetric = a.metrics.firstOrNull { it.label == "Tempo" }
        val grade = tempoMetric?.grade ?: if (t.ratio in 2.5..3.6) Grade.OK else Grade.WARN
        MeasureRow(
            "Tempo", fmt(t.ratio), ": 1", grade = grade,
            note = "Montée ${fmt(t.backS, 2)} s, descente ${fmt(t.downS, 2)} s. Repère : environ 3 : 1.",
        )
        HLine()
        MeasureRow("Durée du swing", fmt(t.totalS, 2), "s", note = "De l'adresse à l'impact.")
        HLine()
    }

    // Balle : uniquement si le vol a vraiment été mesuré. Les valeurs typiques par club ne sont pas des mesures.
    val f = a.flight
    if (f != null && f.measured) {
        MeasureRow("Distance de vol", "${f.carryM.roundToInt()}", "m", note = "Calculée à partir de la vitesse et de l'angle de départ mesurés.")
        HLine()
        MetricLine("Vitesse de balle", "${(f.ballSpeed * 3.6).roundToInt()} km/h")
        HLine()
        MetricLine("Angle de départ", "${f.launchDeg.roundToInt()}°")
        HLine()
        Text(
            "Sur l'image : trait plein, balle suivie ; pointillés, vol calculé.",
            Modifier.padding(vertical = Space.s16), color = Ui.Ink3, style = Typo.body,
        )
    } else {
        Column(Modifier.padding(vertical = Space.s16)) {
            Text(
                if (a.status == "no_ball") "Balle non trouvée : distance non mesurée." else "Balle non suivie : distance non mesurée.",
                color = Ui.Ink2, style = Typo.body,
            )
            if (a.status == "no_ball") TextAction("Indiquer la balle", onHint, Modifier.offset(x = -Space.s8))
        }
    }

    // Corps : mesures du squelette (le tempo est déjà au-dessus).
    val body = a.metrics.filter { it.label != "Tempo" }
    for (mt in body) {
        HLine()
        if (mt.value == "—") {
            Text(mt.detail.ifBlank { mt.label }, Modifier.padding(vertical = Space.s16), color = Ui.Ink2, style = Typo.body)
        } else {
            MetricLine(mt.label, mt.value, grade = mt.grade, detail = mt.detail)
        }
    }
}

// -------------------------------------------------------------------- Actions

@Composable
private fun Actions(onCompare: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    PrimaryButton("Comparer", onCompare, Modifier.fillMaxWidth())
    Box(Modifier.height(Space.s16))
    if (confirm) {
        Text(
            "Supprimer cette prise ? La vidéo, l'analyse et les dessins seront effacés.",
            color = Ui.Ink, style = Typo.body,
        )
        Row(Modifier.offset(x = -Space.s8), horizontalArrangement = Arrangement.spacedBy(Space.s16)) {
            TextAction("Supprimer", onDelete)
            TextAction("Annuler", { confirm = false }, color = Ui.Ink2)
        }
    } else {
        Row(Modifier.offset(x = -Space.s8), horizontalArrangement = Arrangement.spacedBy(Space.s16)) {
            TextAction("Partager", onShare)
            TextAction("Supprimer la prise", { confirm = true })
        }
    }
}

@Composable
private fun MoreActions(
    m: ClipMeta,
    analysing: Boolean,
    onHint: () -> Unit,
    onReanalyse: () -> Unit,
    onClub: (Club) -> Unit,
) {
    Column(Modifier.offset(x = -Space.s8)) {
        TextAction("Indiquer la balle", onHint)
        Text(
            "Touchez la balle sur l'image : l'analyse sera relancée.",
            Modifier.padding(start = Space.s8), color = Ui.Ink3, style = Typo.body,
        )
        Box(Modifier.height(Space.s16))
        TextAction("Réanalyser", onReanalyse, enabled = !analysing)
        if (analysing) {
            Text("Analyse en cours.", Modifier.padding(start = Space.s8), color = Ui.Ink3, style = Typo.body)
        }
    }
    Box(Modifier.height(Space.s32))
    Label("Club")
    Box(Modifier.height(Space.s8))
    val clubs = Club.entries
    for (row in clubs.chunked(4)) {
        Segmented(
            options = row.map { it.label },
            selected = row.indexOf(m.club),
            onSelect = { onClub(row[it]) },
            modifier = Modifier.fillMaxWidth(),
        )
        Box(Modifier.height(Space.s8))
    }
    Text("Changer de club relance l'analyse.", color = Ui.Ink3, style = Typo.body)
}
