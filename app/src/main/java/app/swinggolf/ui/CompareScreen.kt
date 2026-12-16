package app.swinggolf.ui

import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.swinggolf.data.Analysis
import app.swinggolf.data.ClipMeta
import app.swinggolf.data.ClipStore
import app.swinggolf.ui.review.ClipVideo
import app.swinggolf.ui.review.FramePlayer
import app.swinggolf.ui.review.GlassIcon
import app.swinggolf.ui.review.GlassTag
import app.swinggolf.ui.review.LightNavigationBar
import app.swinggolf.ui.review.MeasureSkeleton
import app.swinggolf.ui.review.Speeds
import app.swinggolf.ui.review.SwingPhase
import app.swinggolf.ui.review.Timeline
import app.swinggolf.ui.review.TimelineMark
import app.swinggolf.ui.review.Transport
import app.swinggolf.ui.review.phaseFrames
import app.swinggolf.ui.review.rememberFramePlayer
import app.swinggolf.ui.review.signed
import app.swinggolf.ui.review.timing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Part maximale de l'écran prise par les vidéos. */
private const val VIDEO_SHARE = 0.58f

/**
 * Comparer deux prises (DESIGN.md §4.4) : lecture synchronisée par phase, un seul curseur, vitesse commune,
 * écarts mesurés seulement. [refId] null : choisir la référence dans une feuille.
 */
@Composable
fun CompareScreen(clipId: String, refId: String?, onBack: () -> Unit, onPickRef: (String) -> Unit) {
    BackHandler(onBack = onBack)
    LightNavigationBar()
    val ctx = LocalContext.current
    val store = remember { ClipStore.get(ctx) }
    val a = remember(clipId) { store.get(clipId) }
    val b = remember(refId) { refId?.let { store.get(it) } }
    var picking by remember(refId) { mutableStateOf(refId == null) }

    if (a == null || a.frameCount == 0) {
        Column(Modifier.fillMaxSize().background(Ui.Bg).statusBarsPadding().padding(Space.s16)) {
            IconAction(Lucide.ChevronLeft, "Retour", onBack, tint = Ui.Ink)
            Text(
                "Cette prise n'existe plus : elle a été supprimée ou son fichier est illisible.",
                Modifier.padding(horizontal = Space.s8, vertical = Space.s32), color = Ui.Ink, style = Typo.body,
            )
        }
        return
    }

    key(refId) {
        if (b == null || b.frameCount == 0) {
            NoReference(a, store, missing = refId != null, onBack = onBack, onPick = { picking = true })
        } else {
            Comparison(a, b, store, onBack = onBack, onChangeRef = { picking = true })
        }
    }

    if (picking) {
        ReferenceSheet(store, exclude = clipId, onDismiss = { picking = false }, onPick = {
            picking = false
            onPickRef(it)
        })
    }
}

// -------------------------------------------------------------------- Sans référence

@Composable
private fun NoReference(a: ClipMeta, store: ClipStore, missing: Boolean, onBack: () -> Unit, onPick: () -> Unit) {
    val player = rememberFramePlayer(a, store.video(a.id))
    val backdrop = remember { GlassBackdrop() }
    BoxWithConstraints(Modifier.fillMaxSize().background(Ui.Bg)) {
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val aspect = a.displayW.toFloat() / a.displayH
        val areaH = min(maxHeight * VIDEO_SHARE, top + maxWidth / aspect)
        Column(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
                Box(Modifier.fillMaxWidth().height(areaH).background(Ui.VideoBg)) {
                    BoxWithConstraints(Modifier.fillMaxSize().padding(top = top), contentAlignment = Alignment.Center) {
                        val vw = min(maxWidth, maxHeight * aspect)
                        Box(Modifier.size(vw, vw / aspect)) {
                            ClipVideo(player, backdrop, Modifier.fillMaxSize())
                            GlassTag("Cette prise", Modifier.align(Alignment.BottomStart).padding(Space.s16))
                        }
                    }
                    GlassIcon(Lucide.ChevronLeft, "Retour", onBack, Modifier.padding(top = top).padding(Space.s16))
                }
            }
            Column(Modifier.fillMaxWidth().padding(Space.s24).navigationBarsPadding()) {
                Text(
                    if (missing) "La prise de référence n'existe plus. Choisissez-en une autre."
                    else "Choisissez une prise de référence pour comparer.",
                    color = Ui.Ink, style = Typo.body,
                )
                Box(Modifier.height(Space.s24))
                PrimaryButton("Choisir la référence", onPick, Modifier.fillMaxWidth())
            }
        }
    }
}

// -------------------------------------------------------------------- Synchronisation

/**
 * Correspondance du temps de la prise A vers la prise B : linéaire par morceaux entre les phases communes
 * (adresse, montée, sommet, impact, finish), pente 1 hors de ces repères. Un seul repère : simple décalage.
 */
private class PhaseSync(
    /** (µs dans A, µs dans B), croissants dans les deux prises. */
    val anchors: List<Pair<Long, Long>>,
    /** Phases utilisées, avec leur image dans A (repères de la barre de lecture). */
    val phases: List<Pair<SwingPhase, Int>>,
    /** Une ligne pour dire comment les vidéos sont alignées quand ce n'est pas par phases ; null sinon. */
    val note: String?,
) {
    fun map(usA: Long): Long {
        if (anchors.isEmpty()) return usA
        val (a0, b0) = anchors.first()
        if (anchors.size == 1 || usA <= a0) return usA - a0 + b0
        val (aL, bL) = anchors.last()
        if (usA >= aL) return usA - aL + bL
        val k = anchors.indexOfLast { it.first <= usA }.coerceIn(0, anchors.size - 2)
        val (x0, y0) = anchors[k]
        val (x1, y1) = anchors[k + 1]
        return y0 + ((usA - x0).toDouble() * (y1 - y0) / (x1 - x0)).toLong()
    }

    /** Vitesse relative de B par rapport à A à l'instant [usA] (1 hors des repères). */
    fun slope(usA: Long): Double {
        if (anchors.size < 2) return 1.0
        if (usA <= anchors.first().first || usA >= anchors.last().first) return 1.0
        val k = anchors.indexOfLast { it.first <= usA }.coerceIn(0, anchors.size - 2)
        val (x0, y0) = anchors[k]
        val (x1, y1) = anchors[k + 1]
        return (y1 - y0).toDouble() / (x1 - x0)
    }
}

private fun us(m: ClipMeta, i: Int) = m.ptsUs[i.coerceIn(0, m.frameCount - 1)]

private fun buildSync(ma: ClipMeta, aa: Analysis?, mb: ClipMeta, ab: Analysis?): PhaseSync {
    val pa = aa?.phaseFrames().orEmpty().toMap()
    val pb = ab?.phaseFrames().orEmpty().toMap()
    // Phases présentes dans les deux prises, gardées seulement si elles restent dans le même ordre des deux côtés.
    val common = SwingPhase.entries.filter { it in pa && it in pb }
    val kept = mutableListOf<SwingPhase>()
    for (p in common) {
        val prev = kept.lastOrNull()
        if (prev == null || (pa.getValue(p) > pa.getValue(prev) && pb.getValue(p) > pb.getValue(prev))) kept += p
    }
    if (kept.size >= 2) {
        return PhaseSync(kept.map { us(ma, pa.getValue(it)) to us(mb, pb.getValue(it)) }, kept.map { it to pa.getValue(it) }, null)
    }
    if (kept.size == 1) {
        val p = kept.first()
        val what = if (p == SwingPhase.IMPACT) "l'impact" else p.label.lowercase(Locale.FRANCE)
        return PhaseSync(
            listOf(us(ma, pa.getValue(p)) to us(mb, pb.getValue(p))),
            listOf(p to pa.getValue(p)),
            "Phases incomplètes : vidéos alignées sur $what seulement.",
        )
    }
    if (ma.triggerIndex >= 0 && mb.triggerIndex >= 0) {
        return PhaseSync(
            listOf(us(ma, ma.triggerIndex) to us(mb, mb.triggerIndex)), emptyList(),
            "Phases non détectées : vidéos alignées sur le son de l'impact.",
        )
    }
    return PhaseSync(emptyList(), emptyList(), "Phases non détectées : vidéos alignées sur leur début.")
}

// -------------------------------------------------------------------- Comparaison

@Composable
private fun Comparison(ma: ClipMeta, mb: ClipMeta, store: ClipStore, onBack: () -> Unit, onChangeRef: () -> Unit) {
    val version by store.version.collectAsStateWithLifecycle()
    val analyses by produceState<Pair<Analysis?, Analysis?>?>(null, version) {
        value = withContext(Dispatchers.IO) { store.analysis(ma.id) to store.analysis(mb.id) }
    }
    val aa = analyses?.first
    val ab = analyses?.second
    val sync = remember(analyses) { buildSync(ma, aa, mb, ab) }

    val pa = rememberFramePlayer(ma, store.video(ma.id))
    // La référence ne boucle pas seule : elle suit la prise A.
    val pb = rememberFramePlayer(mb, store.video(mb.id), loop = false)
    val backA = remember { GlassBackdrop() }
    val backB = remember { GlassBackdrop() }

    /** Place A sur l'image [i] et B sur l'image correspondante, à l'image près. */
    fun seekBoth(i: Int) {
        pa.seekToFrame(i)
        val target = sync.map(us(ma, i.coerceIn(0, pa.last))).coerceIn(0, pb.durationUs)
        pb.seekToFrame(pb.nearestFrame(target))
    }

    // Alignement initial, puis à chaque changement de synchronisation (analyses chargées).
    LaunchedEffect(sync) { seekBoth(pa.frame) }

    // Pendant la lecture, B suit A : vitesse ajustée à chaque segment entre phases, recalage si l'écart dépasse
    // 30 ms de vidéo. À l'arrêt, B est replacé exactement sur l'image correspondante.
    LaunchedEffect(pa, pb, sync) {
        var lastSeek = 0L
        while (true) {
            withFrameNanos { }
            if (pa.exo.playWhenReady) {
                val usA = pa.exo.currentPosition * 1000
                val target = sync.map(usA).coerceIn(0, pb.durationUs)
                val speed = (pa.speed * sync.slope(usA)).toFloat().coerceIn(0.1f, 4f)
                if (abs(pb.exo.playbackParameters.speed - speed) > 0.01f) pb.exo.setPlaybackSpeed(speed)
                val now = SystemClock.uptimeMillis()
                val drift = pb.exo.currentPosition * 1000 - target
                if (abs(drift) > 30_000 && now - lastSeek > 400) {
                    pb.exo.seekTo(target / 1000)
                    lastSeek = now
                }
                if (!pb.exo.playWhenReady) pb.exo.play()
            } else if (pb.exo.playWhenReady) {
                pb.pause()
                pb.exo.setPlaybackSpeed(pa.speed)
                seekBoth(pa.frame)
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Ui.Bg)) {
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val layout = videoLayout(
            maxWidth, maxHeight * VIDEO_SHARE - top, Space.s8,
            ma.displayW.toFloat() / ma.displayH, mb.displayW.toFloat() / mb.displayH,
        )
        Column(Modifier.fillMaxSize()) {
            // ---------------------------------------------------------------- Vidéos
            Box(Modifier.fillMaxWidth().height(top + layout.height).background(Ui.VideoBg)) {
                val cells: @Composable () -> Unit = {
                    VideoCell(pa, backA, layout.a, layout.cellA, "Cette prise")
                    VideoCell(pb, backB, layout.b, layout.cellB, "Référence")
                }
                if (layout.sideBySide) {
                    Row(Modifier.padding(top = top), horizontalArrangement = Arrangement.spacedBy(Space.s8)) { cells() }
                } else {
                    Column(Modifier.padding(top = top), verticalArrangement = Arrangement.spacedBy(Space.s8)) { cells() }
                }
                CompositionLocalProvider(LocalGlassBackdrop provides backA) {
                    GlassIcon(Lucide.ChevronLeft, "Retour", onBack, Modifier.padding(top = top).padding(Space.s16))
                }
            }

            // ---------------------------------------------------------------- Lecture
            val last = pa.last.coerceAtLeast(1)
            val frame = pa.frame
            Column(Modifier.fillMaxWidth().padding(horizontal = Space.s24).padding(top = Space.s8)) {
                Timeline(
                    fraction = frame.toFloat() / last,
                    marks = sync.phases.map { (p, i) -> TimelineMark(p.label, i.toFloat() / last) },
                    current = sync.phases.indexOfFirst { it.second == frame },
                    onSeek = { f -> seekBoth((f * last).roundToInt()) },
                    state = "image ${frame + 1} sur ${ma.frameCount}",
                )
                Box(Modifier.height(Space.s8))
                Transport(
                    playing = pa.playing,
                    onToggle = pa::toggle,
                    onStep = { seekBoth(frame + it) },
                    speedIndex = Speeds.indexOf(pa.speed),
                    onSpeed = {
                        pa.setSpeedValue(Speeds[it])
                        pb.setSpeedValue(Speeds[it])
                    },
                ) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        Text("${fmt(us(ma, frame) / 1e6, 3)} s", color = Ui.Ink, style = Typo.tabular(Typo.body))
                        Text("réf. ${fmt(us(mb, pb.frame) / 1e6, 3)} s", color = Ui.Ink3, style = Typo.tabular(Typo.body))
                    }
                }
            }

            // ---------------------------------------------------------------- Écarts
            val scroll = rememberScrollState()
            HLine(Modifier.padding(top = Space.s16).padding(horizontal = Space.s24).alpha(if (scroll.value > 0) 1f else 0f))
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(scroll)
                    .padding(horizontal = Space.s24)
                    .padding(top = Space.s8, bottom = Space.s32)
                    .navigationBarsPadding(),
            ) {
                sync.note?.let {
                    Text(it, color = Ui.Ink2, style = Typo.body)
                    Box(Modifier.height(Space.s16))
                }
                if (analyses == null) {
                    MeasureSkeleton(big = false)
                    HLine()
                    MeasureSkeleton(big = false)
                } else {
                    Differences(ma, aa, mb, ab)
                }
                Box(Modifier.height(Space.s32))
                TextAction("Changer de référence", onChangeRef, Modifier.offset(x = -Space.s8))
            }
        }
    }
}

@Composable
private fun VideoCell(player: FramePlayer, backdrop: GlassBackdrop, video: DpSize, cell: DpSize, label: String) {
    CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
        Box(Modifier.size(cell), contentAlignment = Alignment.Center) {
            Box(Modifier.size(video)) {
                ClipVideo(player, backdrop, Modifier.fillMaxSize())
                GlassTag(label, Modifier.align(Alignment.BottomStart).padding(Space.s8))
            }
        }
    }
}

/** Disposition des deux vidéos : côte à côte ou l'une sur l'autre, celle qui donne la plus grande image. */
private class VideoLayout(val sideBySide: Boolean, val a: DpSize, val b: DpSize, val cellA: DpSize, val cellB: DpSize, val height: Dp)

private fun fit(w: Dp, h: Dp, aspect: Float): DpSize {
    val vw = min(w, h * aspect)
    return DpSize(vw, vw / aspect)
}

private fun videoLayout(width: Dp, maxH: Dp, gap: Dp, aspectA: Float, aspectB: Float): VideoLayout {
    // Côte à côte : chaque vidéo dans une demi-largeur.
    val half = (width - gap) / 2
    val sa = fit(half, maxH, aspectA)
    val sb = fit(half, maxH, aspectB)
    val sideH = maxOf(sa.height, sb.height)
    // L'une sur l'autre : chaque vidéo dans une demi-hauteur.
    val cellH = (maxH - gap) / 2
    val ta = fit(width, cellH, aspectA)
    val tb = fit(width, cellH, aspectB)
    val sideArea = sa.width.value * sa.height.value + sb.width.value * sb.height.value
    val stackArea = ta.width.value * ta.height.value + tb.width.value * tb.height.value
    return if (sideArea >= stackArea) {
        VideoLayout(true, sa, sb, DpSize(half, sideH), DpSize(half, sideH), sideH)
    } else {
        VideoLayout(false, ta, tb, DpSize(width, ta.height), DpSize(width, tb.height), ta.height + gap + tb.height)
    }
}

// -------------------------------------------------------------------- Écarts mesurés

private class DiffRow(val label: String, val a: String, val b: String, val delta: String)

/** Écart chiffré quand les deux valeurs ont le même format avec un seul nombre (« 172° », « ≈ 4 cm »). */
private fun numericDelta(va: String, vb: String): String {
    val num = Regex("-?\\d+(?:,\\d+)?")
    val na = num.findAll(va).toList()
    val nb = num.findAll(vb).toList()
    if (na.size != 1 || nb.size != 1) return ""
    if (va.replace(num, "#") != vb.replace(num, "#")) return ""
    val x = na[0].value.replace(',', '.').toDoubleOrNull() ?: return ""
    val y = nb[0].value.replace(',', '.').toDoubleOrNull() ?: return ""
    val decimals = na[0].value.substringAfter(',', "").length
    val unit = when {
        "°" in va -> "°"
        "cm" in va -> " cm"
        else -> ""
    }
    return signed(x - y, decimals) + unit
}

private fun diffRows(ma: ClipMeta, aa: Analysis?, mb: ClipMeta, ab: Analysis?): List<DiffRow> = buildList {
    val na = "non mesuré"
    val ta = aa?.timing(ma)
    val tb = ab?.timing(mb)
    if (ta != null || tb != null) {
        add(DiffRow("Tempo", ta?.let { "${fmt(it.ratio)} : 1" } ?: na, tb?.let { "${fmt(it.ratio)} : 1" } ?: na,
            if (ta != null && tb != null) signed(ta.ratio - tb.ratio, 1) else ""))
        add(DiffRow("Durée de montée", ta?.let { "${fmt(it.backS, 2)} s" } ?: na, tb?.let { "${fmt(it.backS, 2)} s" } ?: na,
            if (ta != null && tb != null) signed(ta.backS - tb.backS, 2) + " s" else ""))
        add(DiffRow("Durée de descente", ta?.let { "${fmt(it.downS, 2)} s" } ?: na, tb?.let { "${fmt(it.downS, 2)} s" } ?: na,
            if (ta != null && tb != null) signed(ta.downS - tb.downS, 2) + " s" else ""))
    }
    val fa = aa?.flight?.takeIf { it.measured }
    val fb = ab?.flight?.takeIf { it.measured }
    if (fa != null || fb != null) {
        add(DiffRow("Distance de vol", fa?.let { "${it.carryM.roundToInt()} m" } ?: na, fb?.let { "${it.carryM.roundToInt()} m" } ?: na,
            if (fa != null && fb != null) signed((fa.carryM.roundToInt() - fb.carryM.roundToInt()).toDouble(), 0) + " m" else ""))
    }
    // Mesures du corps : même libellé des deux côtés (le tempo est déjà au-dessus).
    fun body(x: Analysis?) = x?.metrics.orEmpty().filter { it.label != "Tempo" && it.value != "—" }.associateBy { it.label }
    val ba = body(aa)
    val bb = body(ab)
    for (label in (ba.keys + bb.keys).distinct()) {
        val va = ba[label]?.value
        val vb = bb[label]?.value
        add(DiffRow(label, va ?: na, vb ?: na, if (va != null && vb != null) numericDelta(va, vb) else ""))
    }
}

@Composable
private fun Differences(ma: ClipMeta, aa: Analysis?, mb: ClipMeta, ab: Analysis?) {
    val rows = diffRows(ma, aa, mb, ab)
    if (rows.isEmpty()) {
        Text(
            "Aucune mesure commune : analysez les deux prises, golfeur entier dans le cadre, pour voir les écarts.",
            color = Ui.Ink2, style = Typo.body,
        )
        return
    }
    Row(Modifier.fillMaxWidth().padding(bottom = Space.s8)) {
        Label("Cette prise", Modifier.weight(1f))
        Label("Référence", Modifier.weight(1f))
        Label("Écart", Modifier.weight(1f).wrapEnd())
    }
    HLine()
    for (r in rows) {
        Column(Modifier.fillMaxWidth().padding(vertical = Space.s16)) {
            Label(r.label)
            Box(Modifier.height(Space.s8))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Text(r.a, Modifier.weight(1f), color = Ui.Ink, style = Typo.tabular(Typo.bodyStrong))
                Text(r.b, Modifier.weight(1f), color = Ui.Ink, style = Typo.tabular(Typo.bodyStrong))
                Text(r.delta, Modifier.weight(1f), color = Ui.Ink2, style = Typo.tabular(Typo.body), textAlign = TextAlign.End)
            }
        }
        HLine()
    }
    Text(
        "Écart = cette prise moins la référence.",
        Modifier.padding(top = Space.s16), color = Ui.Ink3, style = Typo.body,
    )
}

/** Libellé aligné à droite dans sa colonne. */
private fun Modifier.wrapEnd() = this.then(Modifier.layout { m, c ->
    val p = m.measure(c.copy(minWidth = 0))
    val w = c.maxWidth
    layout(w, p.height) { p.place(w - p.width, 0) }
})

// -------------------------------------------------------------------- Choix de la référence

@Composable
private fun ReferenceSheet(store: ClipStore, exclude: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val clips by store.clips.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { store.refresh() } }
    val others = clips.filter { it.id != exclude }
    AppSheet("Choisir la référence", onDismiss = onDismiss) {
        if (others.isEmpty()) {
            Text(
                "Aucune autre prise. Enregistrez un autre swing pour le comparer à celui-ci.",
                color = Ui.Ink2, style = Typo.body,
            )
            return@AppSheet
        }
        Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
            others.forEachIndexed { i, c ->
                ListRow(onClick = { onPick(c.id) }, Modifier.fullBleed(Space.s24), divider = i < others.lastIndex) {
                    ClipThumb(store, c)
                    ClipSummary(store, c, Modifier.weight(1f))
                }
            }
        }
    }
}

/** Ligne sur toute la largeur de la feuille, malgré la marge de son contenu. */
private fun Modifier.fullBleed(margin: Dp) = this.then(Modifier.layout { m, c ->
    val extra = (margin * 2).roundToPx()
    val p = m.measure(c.copy(minWidth = c.minWidth + extra, maxWidth = c.maxWidth + extra))
    layout(p.width - extra, p.height) { p.place(-extra / 2, 0) }
})

@Composable
private fun ClipThumb(store: ClipStore, c: ClipMeta) {
    val thumb by produceState<ImageBitmap?>(null, c.id) {
        value = withContext(Dispatchers.IO) {
            store.thumb(c.id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() }
        }
    }
    Box(Modifier.width(96.dp).aspectRatio(16f / 9).clip(Radius.thumb).background(Ui.VideoBg)) {
        thumb?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

@Composable
private fun ClipSummary(store: ClipStore, c: ClipMeta, modifier: Modifier) {
    val tempo by produceState<String?>(null, c.id) {
        value = withContext(Dispatchers.IO) { store.analysis(c.id)?.timing(c)?.let { "tempo ${fmt(it.ratio)} : 1" } }
    }
    val time = SimpleDateFormat("d MMM, HH:mm", Locale.FRANCE).format(Date(c.createdMs))
    Column(modifier) {
        Text(c.club.label, color = Ui.Ink, style = Typo.bodyStrong)
        Text(listOfNotNull(time, tempo).joinToString(" · "), color = Ui.Ink3, style = Typo.tabular(Typo.body))
    }
}
