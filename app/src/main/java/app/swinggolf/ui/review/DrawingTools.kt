package app.swinggolf.ui.review

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.swinggolf.data.DrawKind
import app.swinggolf.data.Drawing
import app.swinggolf.data.NPoint
import app.swinggolf.ui.HLine
import app.swinggolf.ui.IconAction
import app.swinggolf.ui.Label
import app.swinggolf.ui.Lucide
import app.swinggolf.ui.Radius
import app.swinggolf.ui.Segmented
import app.swinggolf.ui.Space
import app.swinggolf.ui.TextAction
import app.swinggolf.ui.Typo
import app.swinggolf.ui.Ui
import app.swinggolf.ui.fmt
import kotlin.math.abs
import kotlin.math.hypot

/** État des dessins d'une prise : éléments enregistrés, outil actif, sélection et tracé en cours. */
@Stable
class DrawState(initial: List<Drawing>) {
    var items by mutableStateOf(initial)
    var tool by mutableStateOf(DrawKind.LINE)
    var selected by mutableStateOf<Long?>(null)
    /** Tracé en cours ; pour un angle, reste en attente après le premier côté. */
    var pending by mutableStateOf<Drawing?>(null)

    val instruction: String
        get() = when {
            pending?.kind == DrawKind.ANGLE && pending?.pts?.size == 2 -> "Glissez pour placer le second côté."
            selected != null -> "Déplacez une poignée pour ajuster, ou touchez ailleurs pour dessiner."
            tool == DrawKind.LINE -> "Glissez sur l'image pour tracer une ligne."
            tool == DrawKind.ANGLE -> "Glissez depuis le sommet de l'angle pour tracer le premier côté."
            else -> "Glissez depuis le centre pour tracer un cercle."
        }
}

/** Nom affiché d'un dessin : « Ligne 2 », « Angle 1 »… numéroté par type, dans l'ordre de création. */
fun nameOf(d: Drawing, all: List<Drawing>): String {
    val n = all.filter { it.kind == d.kind }.indexOfFirst { it.id == d.id } + 1
    val kind = when (d.kind) {
        DrawKind.LINE -> "Ligne"
        DrawKind.ANGLE -> "Angle"
        DrawKind.CIRCLE -> "Cercle"
    }
    return "$kind $n"
}

/** Mesure d'un dessin : valeur et unité, ou null (cercle). */
fun measureOf(d: Drawing, w: Int, h: Int): Pair<String, String?>? {
    val a = d.angleDeg(w, h) ?: return null
    return when (d.kind) {
        DrawKind.LINE -> "${fmt(a, 0)}°" to "de la verticale"
        else -> "${fmt(a, 0)}°" to null
    }
}

/**
 * Gestes de dessin sur la vidéo, en coordonnées normalisées. Toucher sélectionne l'élément le plus proche ;
 * glisser une poignée de l'élément sélectionné l'ajuste ; glisser ailleurs trace avec l'outil actif.
 * [onCommit] reçoit la liste à enregistrer.
 */
suspend fun PointerInputScope.drawingGestures(state: DrawState, onCommit: (List<Drawing>) -> Unit) {
    val near = 24.dp.toPx()
    val minLen = 16.dp.toPx()
    val w = size.width.toFloat()
    val h = size.height.toFloat()
    fun norm(o: Offset) = NPoint((o.x / w).coerceIn(0f, 1f), (o.y / h).coerceIn(0f, 1f))
    fun px(p: NPoint) = Offset(p.x * w, p.y * h)
    fun update(d: Drawing) {
        state.items = state.items.map { if (it.id == d.id) d else it }
    }

    awaitEachGesture {
        val down = awaitFirstDown()
        down.consume()
        val start = down.position
        val sel = state.items.firstOrNull { it.id == state.selected }
        val pend = state.pending

        // Que fait ce geste ? Poignée de la sélection, second côté d'un angle, ou nouveau tracé.
        var handle = -1
        var moveCircle = false
        if (sel != null && pend == null) {
            val pts = sel.pts.map(::px)
            if (sel.kind == DrawKind.CIRCLE) {
                val r = (pts[1] - pts[0]).getDistance()
                when {
                    (start - pts[0]).getDistance() <= near -> moveCircle = true
                    abs((start - pts[0]).getDistance() - r) <= near -> handle = 1
                }
            } else {
                handle = pts.indices.minByOrNull { (pts[it] - start).getDistance() }
                    ?.takeIf { (pts[it] - start).getDistance() <= near } ?: -1
            }
        }
        val circleStart = sel?.pts

        var dragged = false
        var last = start
        while (true) {
            val ev = awaitPointerEvent()
            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
            if (!ch.pressed) break
            ch.consume()
            if (!dragged && (ch.position - start).getDistance() < viewConfiguration.touchSlop) continue
            dragged = true
            last = ch.position
            when {
                moveCircle && sel != null && circleStart != null -> {
                    val dx = (last.x - start.x) / w
                    val dy = (last.y - start.y) / h
                    update(sel.copy(pts = circleStart.map { NPoint(it.x + dx, it.y + dy) }))
                }
                handle >= 0 && sel != null -> {
                    val cur = state.items.first { it.id == sel.id }
                    update(cur.copy(pts = cur.pts.mapIndexed { k, p -> if (k == handle) norm(last) else p }))
                }
                pend != null && pend.kind == DrawKind.ANGLE && pend.pts.size >= 2 ->
                    state.pending = pend.copy(pts = pend.pts.take(2) + norm(last))
                else -> {
                    state.selected = null
                    state.pending = when (state.tool) {
                        DrawKind.ANGLE -> Drawing(down.uptimeMillis, DrawKind.ANGLE, listOf(norm(last), norm(start)))
                        else -> Drawing(down.uptimeMillis, state.tool, listOf(norm(start), norm(last)))
                    }
                }
            }
        }

        if (!dragged) {
            // Toucher : sélectionne l'élément le plus proche, ou désélectionne.
            if (state.pending == null) {
                val hit = state.items.minByOrNull { distance(it, start, ::px) }
                state.selected = hit?.takeIf { distance(it, start, ::px) <= near }?.id
            }
            return@awaitEachGesture
        }
        val p = state.pending
        when {
            moveCircle || handle >= 0 -> onCommit(state.items)
            p == null -> Unit
            p.kind == DrawKind.ANGLE && p.pts.size == 2 -> {
                // Premier côté posé : on attend le second, sauf s'il est trop court.
                if ((px(p.pts[0]) - px(p.pts[1])).getDistance() < minLen) state.pending = null
            }
            else -> {
                val long = when (p.kind) {
                    DrawKind.ANGLE -> (px(p.pts[2]) - px(p.pts[1])).getDistance() >= minLen
                    else -> (px(p.pts[1]) - px(p.pts[0])).getDistance() >= minLen
                }
                state.pending = null
                if (long) {
                    state.items = state.items + p
                    state.selected = p.id
                    onCommit(state.items)
                }
            }
        }
    }
}

/** Distance en pixels entre un point et le tracé d'un dessin. */
private fun distance(d: Drawing, o: Offset, px: (NPoint) -> Offset): Float {
    val p = d.pts.map(px)
    return when (d.kind) {
        DrawKind.LINE -> segDist(o, p[0], p[1])
        DrawKind.ANGLE -> minOf(segDist(o, p[1], p[0]), segDist(o, p[1], p[2]))
        DrawKind.CIRCLE -> {
            val r = (p[1] - p[0]).getDistance()
            val c = (o - p[0]).getDistance()
            minOf(abs(c - r), c)
        }
    }
}

private fun segDist(o: Offset, a: Offset, b: Offset): Float {
    val abx = b.x - a.x
    val aby = b.y - a.y
    val len2 = abx * abx + aby * aby
    val t = if (len2 == 0f) 0f else (((o.x - a.x) * abx + (o.y - a.y) * aby) / len2).coerceIn(0f, 1f)
    return hypot(o.x - (a.x + t * abx), o.y - (a.y + t * aby))
}

private val ToolKinds = listOf(DrawKind.LINE, DrawKind.ANGLE, DrawKind.CIRCLE)

/**
 * Feuille d'outils de dessin, posée sous la vidéo (non modale : on dessine sur l'image pendant qu'elle est ouverte).
 * Rayon haut 12, poignée 4 × 32, ombre unique de feuille, fermeture par « Fermer ».
 */
@Composable
fun DrawingSheet(
    state: DrawState,
    videoW: Int,
    videoH: Int,
    onClose: () -> Unit,
    onCommit: (List<Drawing>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmClear by remember { mutableStateOf(false) }
    Column(
        modifier
            .fillMaxWidth()
            .sheetShadow()
            .clip(Radius.sheet)
            .background(Ui.Surface)
            .padding(horizontal = Space.s24)
            .padding(bottom = Space.s24),
    ) {
        Box(Modifier.fillMaxWidth().padding(top = Space.s8), contentAlignment = Alignment.Center) {
            Box(Modifier.width(32.dp).height(4.dp).clip(Radius.pill).background(Ui.Line))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Dessin", Modifier.weight(1f), style = Typo.title, color = Ui.Ink)
            TextAction("Fermer", onClose)
        }
        Box(Modifier.height(Space.s8))
        Segmented(
            options = listOf("Ligne", "Angle", "Cercle"),
            selected = ToolKinds.indexOf(state.tool),
            onSelect = {
                state.tool = ToolKinds[it]
                state.pending = null
                state.selected = null
            },
            labels = listOf("Outil ligne", "Outil angle", "Outil cercle"),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(state.instruction, Modifier.padding(top = Space.s16), color = Ui.Ink2, style = Typo.body)

        if (state.items.isNotEmpty()) {
            Box(Modifier.height(Space.s16))
            HLine()
            for (d in state.items) {
                DrawingRow(
                    d, state.items, videoW, videoH,
                    selected = d.id == state.selected,
                    onSelect = { state.selected = if (state.selected == d.id) null else d.id },
                    onDelete = {
                        state.items = state.items.filter { it.id != d.id }
                        if (state.selected == d.id) state.selected = null
                        onCommit(state.items)
                    },
                )
                HLine()
            }
            Box(Modifier.height(Space.s8))
            if (confirmClear) {
                Text(
                    "Effacer ${state.items.size} dessin${if (state.items.size > 1) "s" else ""} ?",
                    color = Ui.Ink, style = Typo.body,
                )
                Row(Modifier.offset(x = -Space.s8), horizontalArrangement = Arrangement.spacedBy(Space.s16)) {
                    TextAction("Effacer", {
                        state.items = emptyList()
                        state.selected = null
                        state.pending = null
                        confirmClear = false
                        onCommit(emptyList())
                    })
                    TextAction("Annuler", { confirmClear = false }, color = Ui.Ink2)
                }
            } else {
                TextAction("Tout effacer", { confirmClear = true }, Modifier.offset(x = -Space.s8))
            }
        }
    }
}

/** Ligne d'un dessin : nom, mesure éventuelle, suppression. Toucher la ligne sélectionne le dessin. */
@Composable
fun DrawingRow(
    d: Drawing,
    all: List<Drawing>,
    videoW: Int,
    videoH: Int,
    selected: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    val name = nameOf(d, all)
    val m = measureOf(d, videoW, videoH)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clickable(role = Role.Button, onClick = onSelect)
            .semantics(mergeDescendants = true) {
                this.selected = selected
                contentDescription = buildString {
                    append(name)
                    if (m != null) append(" : " + listOfNotNull(m.first, m.second).joinToString(" "))
                    if (selected) append(", sélectionné")
                }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = Space.s8)) {
            Label(name, color = if (selected) Ui.Ink else Ui.Ink3)
            if (m != null) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(m.first, Modifier.alignByBaseline(), color = Ui.Ink, style = Typo.tabular(Typo.title))
                    m.second?.let {
                        Text(it, Modifier.alignByBaseline().padding(start = Space.s8), color = Ui.Ink2, style = Typo.body)
                    }
                }
            } else {
                Text("Pas de mesure", color = Ui.Ink3, style = Typo.body)
            }
        }
        if (selected) Text("Sélectionné", Modifier.padding(end = Space.s8), color = Ui.Ink2, style = Typo.body)
        IconAction(Lucide.Trash, "Supprimer $name", onDelete, tint = Ui.Ink2)
    }
}

/**
 * Ombre unique des feuilles (DESIGN.md §3) : 0 −1 px 3 px à 8 %. Teinte sombre fixe (video-bg, proche de ink clair) :
 * en mode sombre, ink devient clair et ferait une ombre lumineuse.
 */
fun Modifier.sheetShadow(): Modifier =
    dropShadow(Radius.sheet, Shadow(radius = 3.dp, color = Ui.VideoBg, offset = DpOffset(0.dp, (-1).dp), alpha = .08f))
