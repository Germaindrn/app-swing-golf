package app.swinggolf.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.swinggolf.analysis.AnalysisQueue
import app.swinggolf.data.ClipStore
import app.swinggolf.data.Settings
import app.swinggolf.ui.home.ClubFilter
import app.swinggolf.ui.home.Demo
import app.swinggolf.ui.home.HeroSwing
import app.swinggolf.ui.home.HomeClip
import app.swinggolf.ui.home.MoreRow
import app.swinggolf.ui.home.Session
import app.swinggolf.ui.home.SessionHeader
import app.swinggolf.ui.home.SettingsSheet
import app.swinggolf.ui.home.SwingRow
import app.swinggolf.ui.home.SwingSummary
import app.swinggolf.ui.home.TempoChart
import app.swinggolf.ui.home.TempoPoint
import app.swinggolf.ui.home.demoClips
import app.swinggolf.ui.home.demoMode
import app.swinggolf.ui.home.isDemoId
import app.swinggolf.ui.home.sessionsOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Lignes visibles d'une ancienne séance avant « Voir les autres swings ». */
private const val FOLDED_ROWS = 3

/**
 * Historique (DESIGN.md §4.3) : séances de la plus récente à la plus ancienne, gros plan sur la
 * dernière, filtre par club, graphique du tempo quand il y a assez de séances, et une seule
 * action principale épinglée en bas : « Enregistrer ».
 */
@Composable
fun HomeScreen(onCapture: () -> Unit, onOpenClip: (String) -> Unit, onDiagnostic: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { ClipStore.get(ctx) }
    val demo = remember { demoMode(ctx) }
    val metas by store.clips.collectAsStateWithLifecycle()
    val version by store.version.collectAsStateWithLifecycle()
    val progress by AnalysisQueue.progress.collectAsStateWithLifecycle()
    var showSettings by rememberSaveable { mutableStateOf(false) }

    // Résumés des analyses, relus seulement quand un fichier d'analyse change.
    val cache = remember { ConcurrentHashMap<String, Pair<Long, SwingSummary>>() }
    val summaries by produceState<Map<String, SwingSummary>?>(null, metas, version) {
        value = withContext(Dispatchers.IO) {
            metas.mapNotNull { m ->
                val f = store.analysisFile(m.id)
                val modified = f.lastModified().takeIf { f.exists() } ?: return@mapNotNull null
                val hit = cache[m.id]?.takeIf { it.first == modified }?.second
                val s = hit ?: store.analysis(m.id)?.let(SwingSummary::of)?.also { cache[m.id] = modified to it }
                s?.let { m.id to it }
            }.toMap()
        }
    }

    val clips = remember(metas, summaries, progress, demo) {
        val read = summaries != null
        val real = metas.map { HomeClip(it.id, it.createdMs, it.club, summaries?.get(it.id), progress[it.id], read) }
        when (demo) {
            Demo.NONE -> real
            Demo.EMPTY -> emptyList()
            Demo.SESSIONS -> real + demoClips(real.firstOrNull()?.createdMs ?: System.currentTimeMillis())
        }
    }

    HomeContent(
        clips = clips,
        store = store,
        version = version,
        onCapture = onCapture,
        onOpenClip = { if (!isDemoId(it)) onOpenClip(it) },
        onSettings = { showSettings = true },
    )

    if (showSettings) {
        SettingsSheet(
            Settings(ctx),
            onDismiss = { showSettings = false },
            onDiagnostic = { showSettings = false; onDiagnostic() },
        )
    }
}

@Composable
private fun HomeContent(
    clips: List<HomeClip>,
    store: ClipStore?,
    version: Int,
    onCapture: () -> Unit,
    onOpenClip: (String) -> Unit,
    onSettings: () -> Unit,
) {
    // Filtre : « Tous » puis les seuls clubs présents, dans l'ordre du sac.
    val clubs = remember(clips) { clips.map { it.club }.distinct().sortedBy { it.ordinal } }
    var clubName by rememberSaveable { mutableStateOf<String?>(null) }
    val club = clubs.firstOrNull { it.name == clubName }
    val sessions = remember(clips, club) {
        sessionsOf(clips).mapNotNull { s ->
            val kept = if (club == null) s.clips else s.clips.filter { it.club == club }
            if (kept.isEmpty()) null else Session(s.key, kept)
        }
    }
    // Graphique seulement s'il montre une vraie évolution : 3 séances avec un tempo au minimum.
    val tempo = remember(sessions) {
        sessions.mapNotNull { s -> s.meanTempo?.let { TempoPoint(s.endMs, it) } }.take(10).reversed()
    }
    var expanded by rememberSaveable { mutableStateOf(setOf<String>()) }

    val list = rememberLazyListState()
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(
        Modifier
            .fillMaxSize()
            .background(Ui.Bg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
    ) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            contentPadding = PaddingValues(bottom = nav + Touch.key + Space.s32 + Space.s16),
        ) {
            item(key = "header") { Header(onSettings) }
            item(key = "gap-header") { Gap(Space.s48) }

            if (clips.isEmpty()) {
                item(key = "empty") { EmptyState() }
                return@LazyColumn
            }

            if (clubs.size > 1) {
                item(key = "filter") {
                    ClubFilter(
                        options = listOf("Tous") + clubs.map { it.label },
                        selected = if (club == null) 0 else clubs.indexOf(club) + 1,
                        onSelect = { i -> clubName = if (i == 0) null else clubs[i - 1].name },
                    )
                }
                item(key = "gap-filter") { Gap(Space.s32) }
            }

            sessions.forEachIndexed { k, s ->
                if (k == 0) {
                    latestSession(s, store, version, onOpenClip)
                    if (tempo.size >= 3) {
                        item(key = "gap-chart") { Gap(Space.s48) }
                        item(key = "chart") { TempoChart(tempo) }
                    }
                    item(key = "gap-latest") { Gap(Space.s48) }
                } else {
                    val open = s.key in expanded || s.clips.size <= FOLDED_ROWS + 1
                    olderSession(s, store, version, onOpenClip, open) { expanded = expanded + s.key }
                    item(key = "gap-${s.key}") { Gap(Space.s32) }
                }
            }
        }

        // Action principale unique, épinglée en bas sur le fond de l'écran.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Ui.Bg)) {
            if (list.canScrollForward) HLine()
            Box(Modifier.navigationBarsPadding().padding(horizontal = Space.s24, vertical = Space.s16)) {
                PrimaryButton("Enregistrer", onCapture, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun Header(onSettings: () -> Unit) {
    // L'icône a une cible de 48 : décalée de 8 vers le bord, son tracé reste près de la marge de 24.
    Row(
        Modifier.fillMaxWidth().padding(start = Space.s24, end = Space.s8, top = Space.s16),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("SwingLog", Modifier.weight(1f).semantics { heading() }, color = Ui.Ink, style = Typo.headline)
        IconAction(Lucide.Settings2, "Réglages", onSettings, tint = Ui.Ink)
    }
}

@Composable
private fun EmptyState() {
    Column(Modifier.padding(horizontal = Space.s24).widthIn(max = 480.dp)) {
        Text("Aucun swing enregistré.", color = Ui.Ink, style = Typo.title)
        Gap(Space.s8)
        Text(
            "Posez le téléphone à hauteur de hanche, derrière la balle, puis appuyez sur Enregistrer.",
            color = Ui.Ink2,
            style = Typo.body,
        )
    }
}

@Composable
private fun Gap(h: androidx.compose.ui.unit.Dp) = Box(Modifier.height(h))

/** Séance la plus récente : gros plan sur le dernier swing, puis les autres en lignes. */
private fun LazyListScope.latestSession(
    s: Session,
    store: ClipStore?,
    version: Int,
    onOpen: (String) -> Unit,
) {
    item(key = "head-${s.key}") { SessionHeader(s) }
    item(key = "gap-head-${s.key}") { Gap(Space.s16) }
    val hero = s.clips.first()
    item(key = hero.id) { HeroSwing(hero, store, version, onOpen) }
    val rest = s.clips.drop(1)
    if (rest.isNotEmpty()) item(key = "gap-hero") { Gap(Space.s16) }
    rest.forEachIndexed { i, c ->
        item(key = c.id) { SwingRow(c, store, version, onOpen, divider = i < rest.lastIndex) }
    }
}

/** Ancienne séance : lignes compactes, repliées au-delà de quelques swings. */
private fun LazyListScope.olderSession(
    s: Session,
    store: ClipStore?,
    version: Int,
    onOpen: (String) -> Unit,
    open: Boolean,
    onExpand: () -> Unit,
) {
    item(key = "head-${s.key}") { SessionHeader(s) }
    item(key = "gap-head-${s.key}") { Gap(Space.s8) }
    val shown = if (open) s.clips else s.clips.take(FOLDED_ROWS)
    shown.forEachIndexed { i, c ->
        item(key = c.id) { SwingRow(c, store, version, onOpen, divider = i < shown.lastIndex || !open) }
    }
    if (!open) item(key = "more-${s.key}") { MoreRow(s.clips.size - shown.size, onExpand) }
}
