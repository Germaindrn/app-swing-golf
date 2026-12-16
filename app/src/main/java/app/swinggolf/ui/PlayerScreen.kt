package app.swinggolf.ui

import android.graphics.Color as AndroidColor
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetScaffoldState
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
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import app.swinggolf.data.ClipMeta
import app.swinggolf.data.ClipStore
import app.swinggolf.data.Club
import app.swinggolf.data.Flight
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

private val Speeds = listOf("1/8" to 0.125f, "1/4" to 0.25f, "1/2" to 0.5f, "1×" to 1f)
private const val DEFAULT_SPEED = 0.25f

/** Phases du swing : clé dans Analysis.phases, libellé et couleur du repère sur la barre de lecture. */
private class Phase(val key: String, val label: String, val color: Color)

private val Phases = listOf(
    Phase("address", "Adresse", Blue),
    Phase("top", "Sommet", Yellow),
    Phase("impact", "Impact", Red),
    Phase("finish", "Finish", Green),
)

/** Segments du squelette (indices des points MediaPipe Pose). */
private val Bones = listOf(
    11 to 12, 11 to 13, 13 to 15, 12 to 14, 14 to 16,
    11 to 23, 12 to 24, 23 to 24,
    23 to 25, 25 to 27, 24 to 26, 26 to 28,
)
private val Joints = listOf(0) + (11..16) + (23..28)

/** Chiffres à chasse fixe : le compteur d'images ne « danse » pas pendant la lecture. */
private val Tabular = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun PlayerScreen(clipId: String, onBack: () -> Unit, onCompare: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    val store = remember { ClipStore.get(ctx) }
    var meta by remember { mutableStateOf(store.get(clipId)) }
    BackHandler(onBack = onBack)

    val m = meta
    if (m == null || m.frameCount == 0) {
        Column(
            Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            RoundButton("‹", onBack)
            Text("Ce clip n'existe plus.", color = Muted)
        }
        return
    }
    ClipPlayer(m, store, onMetaChange = { meta = it }, onBack = onBack)
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@OptIn(UnstableApi::class)
@Composable
private fun ClipPlayer(m: ClipMeta, store: ClipStore, onMetaChange: (ClipMeta) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val clipId = m.id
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
        onMetaChange(newMeta)
        scope.launch {
            withContext(Dispatchers.IO) { store.saveMeta(newMeta) }
            AnalysisQueue.enqueue(ctx, clipId)
        }
    }

    val phases = remember(analysis) {
        analysis?.let { a ->
            Phases.mapNotNull { p ->
                val i = a.phases[p.key] ?: a.impactIndex.takeIf { p.key == "impact" }
                i?.let { p to it }
            }
        }.orEmpty()
    }

    var showTrace by remember { mutableStateOf(true) }
    var showBody by remember { mutableStateOf(true) }
    var tapMode by remember { mutableStateOf(false) }
    var chromeVisible by remember { mutableStateOf(true) }
    var menuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val scaffoldState = rememberBottomSheetScaffoldState()
    val sheetState = scaffoldState.bottomSheetState
    val sheetExpanded = sheetState.targetValue == SheetValue.Expanded
    fun collapseSheet() {
        scope.launch { sheetState.partialExpand() }
    }

    // Plein écran : commandes masquées (toucher l'image) ou désignation de la balle.
    val immersive = tapMode || !chromeVisible

    // Le dernier BackHandler actif l'emporte : mode balle, puis feuille ouverte, puis retour.
    BackHandler(enabled = sheetExpanded) { collapseSheet() }
    BackHandler(enabled = tapMode) { tapMode = false }

    fun startBallTap() {
        // La balle n'est visible qu'avant le swing : on revient à l'adresse.
        seekToFrame(analysis?.phases?.get("address") ?: 0)
        tapMode = true
        collapseSheet()
    }

    // Hauteur de la feuille repliée = son en-tête mesuré + barre de navigation ; 0 en plein écran.
    val density = LocalDensity.current
    var headerHeight by remember { mutableStateOf(0.dp) }
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val peek by animateDpAsState(if (immersive) 0.dp else headerHeight + navBottom, label = "peek")

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val sheetMaxHeight = maxHeight * 0.85f
        BottomSheetScaffold(
            scaffoldState = scaffoldState,
            sheetPeekHeight = peek,
            sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            sheetContainerColor = Surface1,
            sheetContentColor = Color.White,
            sheetShadowElevation = 0.dp,
            sheetDragHandle = null,
            sheetSwipeEnabled = !immersive,
            containerColor = Color.Black,
            contentColor = Color.White,
            sheetContent = {
                Column(Modifier.fillMaxWidth().heightIn(max = sheetMaxHeight)) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .onSizeChanged { headerHeight = with(density) { it.height.toDp() } },
                    ) {
                        SheetHandle(onClick = {
                            scope.launch { if (sheetExpanded) sheetState.partialExpand() else sheetState.expand() }
                        })
                        SheetHeader(analysis, loaded, progress, onAnalyse = { AnalysisQueue.enqueue(ctx, clipId) })
                    }
                    Column(
                        Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp)
                            .navigationBarsPadding()
                            .padding(bottom = 24.dp),
                    ) {
                        SheetBody(
                            m = m,
                            analysis = analysis,
                            onClub = { c -> if (c != m.club) updateMeta(m.copy(club = c)) },
                            onBallTap = ::startBallTap,
                        )
                    }
                }
            },
        ) {
            Box(Modifier.fillMaxSize().padding(bottom = peek)) {
                val aspect = m.displayW.toFloat() / m.displayH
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

                // Toucher l'image : désigne la balle en mode balle, sinon affiche / masque les commandes.
                val onVideoTap by rememberUpdatedState<(Offset, Size) -> Unit> { p, area ->
                    if (tapMode) {
                        val r = fitRect(area.width, area.height, aspect)
                        if (r.contains(p)) {
                            val hint = ((p.x - r.left) / r.width).toDouble() to ((p.y - r.top) / r.height).toDouble()
                            updateMeta(m.copy(ballHint = hint))
                            tapMode = false
                        }
                    } else {
                        chromeVisible = !chromeVisible
                        if (!chromeVisible) collapseSheet()
                    }
                }
                Canvas(
                    Modifier
                        .matchParentSize()
                        .pointerInput(Unit) {
                            detectTapGestures { p -> onVideoTap(p, Size(size.width.toFloat(), size.height.toFloat())) }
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

                // --- Barre du haut ---
                AnimatedVisibility(
                    visible = !immersive,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.TopCenter),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(TopScrim)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 28.dp),
                    ) {
                        RoundButton("‹", onBack)
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(m.club.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text(m.title, color = Muted, fontSize = 13.sp, maxLines = 1)
                        }
                        Box {
                            RoundButton("⋯", { menuOpen = true })
                            DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = { menuOpen = false },
                                containerColor = Surface2,
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Indiquer la balle") },
                                    onClick = { menuOpen = false; startBallTap() },
                                )
                                DropdownMenuItem(
                                    text = { Text("Réanalyser") },
                                    enabled = progress == null,
                                    onClick = { menuOpen = false; AnalysisQueue.enqueue(ctx, clipId) },
                                )
                                DropdownMenuItem(
                                    text = { Text("Supprimer", color = Red) },
                                    onClick = { menuOpen = false; confirmDelete = true },
                                )
                            }
                        }
                    }
                }

                // --- Bandeau du mode balle ---
                AnimatedVisibility(
                    visible = tapMode,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .padding(12.dp),
                ) {
                    Glass(Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        ) {
                            Text(
                                "Touche la balle sur l'image, avant le swing",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { tapMode = false }) { Text("Annuler", color = Yellow) }
                        }
                    }
                }

                // --- Commandes de lecture ---
                AnimatedVisibility(
                    visible = !immersive,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(BottomScrim)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                            .padding(start = 12.dp, end = 12.dp, top = 40.dp, bottom = 12.dp),
                    ) {
                        if (phases.isNotEmpty()) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                            ) {
                                phases.forEach { (p, i) ->
                                    Pill(p.label, selected = frame == i, color = GlassBg, onClick = { seekToFrame(i) })
                                }
                            }
                        }
                        Glass(
                            Modifier
                                .fillMaxWidth()
                                // Absorbe les touches entre les boutons : sinon elles masqueraient les commandes.
                                .pointerInput(Unit) { detectTapGestures { } },
                        ) {
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                                Text(
                                    "%.3f s · image %d/%d".format(Locale.FRANCE, m.ptsUs[frame] / 1e6, frame + 1, m.frameCount),
                                    color = Muted,
                                    fontSize = 12.sp,
                                    style = Tabular,
                                )
                                FrameScrubber(frame, last, phases, onSeek = ::seekToFrame)
                                Row(
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    StepButton("−10") { seekToFrame(frame - 10) }
                                    StepButton("−1") { seekToFrame(frame - 1) }
                                    RoundButton(
                                        // U+FE0E : forme texte, pas emoji
                                        if (playing) "❚❚" else "▶︎",
                                        { if (playing) player.pause() else player.play() },
                                        size = 60.dp,
                                        background = Color.White,
                                        contentColor = Color.Black,
                                    )
                                    StepButton("+1") { seekToFrame(frame + 1) }
                                    StepButton("+10") { seekToFrame(frame + 10) }
                                }
                                Spacer(Modifier.height(12.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    OldSegmented(
                                        options = Speeds.map { it.first },
                                        selected = Speeds.indexOfFirst { it.second == speed },
                                        onSelect = { i ->
                                            speed = Speeds[i].second
                                            player.setPlaybackSpeed(speed)
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                    Pill("Tracé", selected = showTrace, onClick = { showTrace = !showTrace })
                                    Pill("Corps", selected = showBody, onClick = { showBody = !showBody })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = Surface1,
            title = { Text("Supprimer ce swing ?") },
            text = { Text("La vidéo et son analyse seront effacées.", color = Muted) },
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
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler", color = Color.White) } },
        )
    }
}

@Composable
private fun StepButton(label: String, onClick: () -> Unit) =
    RoundButton(label, onClick, size = 46.dp, background = Color.White.copy(alpha = .08f))

/** Barre de lecture image par image, avec un repère coloré par phase du swing. */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FrameScrubber(frame: Int, last: Int, markers: List<Pair<Phase, Int>>, onSeek: (Int) -> Unit) {
    // Valeur locale pendant le glissement : la position du lecteur suit avec un léger retard.
    var dragging by remember { mutableStateOf<Float?>(null) }
    val span = max(last, 1).toFloat()
    Slider(
        value = dragging ?: frame.toFloat(),
        onValueChange = {
            dragging = it
            onSeek(it.roundToInt())
        },
        onValueChangeFinished = { dragging = null },
        valueRange = 0f..span,
        thumb = { Box(Modifier.size(18.dp).background(Color.White, CircleShape)) },
        track = { state ->
            Canvas(Modifier.fillMaxWidth().height(18.dp)) {
                val cy = size.height / 2
                val line = 4.dp.toPx()
                val played = (state.value / span).coerceIn(0f, 1f) * size.width
                drawLine(Color.White.copy(alpha = .22f), Offset(0f, cy), Offset(size.width, cy), line, StrokeCap.Round)
                drawLine(Color.White, Offset(0f, cy), Offset(played, cy), line, StrokeCap.Round)
                val half = 7.dp.toPx()
                for ((p, i) in markers) {
                    val x = size.width * i / span
                    drawLine(p.color, Offset(x, cy - half), Offset(x, cy + half), 3.dp.toPx(), StrokeCap.Round)
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SheetHandle(onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(top = 10.dp, bottom = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(width = 36.dp, height = 5.dp).background(Color.White.copy(alpha = .3f), CircleShape))
    }
}

/** En-tête toujours visible de la feuille : progression, bouton d'analyse ou chiffres clés. */
@Composable
private fun SheetHeader(
    analysis: Analysis?,
    loaded: Boolean,
    progress: AnalysisQueue.Progress?,
    onAnalyse: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
        when {
            progress != null -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(progress.step, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text("${(progress.fraction * 100).roundToInt()} %", color = Muted, fontSize = 13.sp, style = Tabular)
                }
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    color = Green,
                    trackColor = Surface2,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            analysis == null -> if (loaded) BigButton("Analyser", onAnalyse)
            else -> {
                if (analysis.flight == null) {
                    val (text, color) = when {
                        analysis.status == "no_ball" -> "Balle non trouvée · indique-la avec ⋯" to Orange
                        analysis.message.isNotEmpty() -> analysis.message to (if (analysis.ok) Muted else Red)
                        else -> "Pas de mesure de balle" to Muted
                    }
                    Text(
                        text,
                        color = color,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val stats = keyStats(analysis)
                if (stats.isNotEmpty()) {
                    if (analysis.flight == null) Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        stats.forEach { (value, label) -> StatTile(value, label, Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** Trois chiffres au plus pour la feuille repliée : carry, vitesse de balle, tempo (ou vitesse du club). */
private fun keyStats(a: Analysis): List<Pair<String, String>> {
    val f = a.flight
    val tempo = a.metrics.firstOrNull { it.label == "Tempo" }
    return buildList {
        if (f != null) {
            add("${f.carryM.roundToInt()} m" to "Carry")
            add("${kmh(f.ballSpeed)}" to "Balle km/h")
        }
        when {
            tempo != null -> add(tempo.value.replace(" ", "") to "Tempo")
            f != null -> add("${kmh(f.clubSpeed)}" to "Club km/h")
        }
    }
}

/** Contenu visible une fois la feuille ouverte. */
@Composable
private fun SheetBody(m: ClipMeta, analysis: Analysis?, onClub: (Club) -> Unit, onBallTap: () -> Unit) {
    if (analysis != null) {
        SectionLabel("Balle")
        val f = analysis.flight
        when {
            f != null -> FlightDetails(f)
            analysis.status == "no_ball" -> {
                Text("Balle non trouvée", color = Orange, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(
                    "Montre-la sur l'image : l'analyse sera relancée.",
                    color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
                )
                Pill("Indiquer la balle", onClick = onBallTap)
            }
            analysis.message.isNotEmpty() -> Text(analysis.message, color = if (analysis.ok) Muted else Red, fontSize = 14.sp)
        }
    }

    SectionLabel("Club")
    ChoiceRow(
        items = Club.entries.map { it.label },
        selected = m.club.ordinal,
        onSelect = { onClub(Club.entries[it]) },
    )
    Text(
        "Changer de club relance l'analyse.",
        color = Muted, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp, top = 8.dp),
    )

    val metrics = analysis?.metrics.orEmpty()
    if (metrics.isNotEmpty()) {
        SectionLabel("Corps")
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface2)) {
            metrics.forEachIndexed { i, mt ->
                if (i > 0) HorizontalDivider(color = Color.White.copy(alpha = .08f), modifier = Modifier.padding(start = 34.dp))
                MetricRow(mt)
            }
        }
    }
}

@Composable
private fun FlightDetails(f: Flight) {
    val tiles = listOf(
        "≈ ${f.carryM.roundToInt()} m" to "Carry",
        "${kmh(f.ballSpeed)}" to "Balle km/h",
        "≈ ${kmh(f.clubSpeed)}" to "Club km/h",
        "${f.launchDeg.roundToInt()}°" to "Départ",
        direction(f.dirDeg) to "Direction",
        "${f.apexM.roundToInt()} m" to "Hauteur max",
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (value, label) -> StatTile(value, label, Modifier.weight(1f)) }
            }
        }
        if (!f.measured) {
            Text(
                "Valeurs typiques pour ce club : la balle n'a pas pu être suivie assez longtemps.",
                color = Orange, fontSize = 13.sp,
            )
        }
        Text(
            "La direction reflète surtout l'orientation de la face du club à l'impact, si le téléphone visait la cible.",
            color = Muted, fontSize = 12.sp,
        )
    }
}

@Composable
private fun MetricRow(mt: Metric) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
        Box(Modifier.padding(top = 6.dp).size(8.dp).background(gradeColor(mt.grade), CircleShape))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row {
                Text(mt.label, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Text(
                    mt.value,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f, fill = false).padding(start = 12.dp),
                )
            }
            if (mt.detail.isNotEmpty()) {
                Text(mt.detail, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

/** Vitesses stockées en m/s. */
private fun kmh(ms: Double) = (ms * 3.6).roundToInt()

/** Direction de départ, positif = à droite de la ligne de visée. */
private fun direction(deg: Double) = when {
    abs(deg) < 1 -> "Droit"
    deg > 0 -> "${abs(deg).roundToInt()}° droite"
    else -> "${abs(deg).roundToInt()}° gauche"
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
