package app.swinggolf.ui.review

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.swinggolf.ui.IconAction
import app.swinggolf.ui.Label
import app.swinggolf.ui.Lucide
import app.swinggolf.ui.Segmented
import app.swinggolf.ui.Space
import app.swinggolf.ui.Touch
import app.swinggolf.ui.Ui
import kotlin.math.abs

/** Repère de phase sur la barre de lecture : position 0–1. */
class TimelineMark(val label: String, val fraction: Float)

/**
 * Barre de lecture (DESIGN.md §4.2) : barre 4 dp, curseur 24 dp en accent, repères de phase en trait 1 dp
 * avec leur libellé en majuscules 12 sp dessous. Toucher près d'un repère s'y cale ; glisser déplace le curseur.
 * [current] : index du repère sur lequel est le curseur (libellé en ink), ou -1.
 */
@Composable
fun Timeline(
    fraction: Float,
    marks: List<TimelineMark>,
    current: Int,
    onSeek: (Float) -> Unit,
    state: String,
    modifier: Modifier = Modifier,
) {
    val inset = 12.dp
    // Les gestes survivent aux recompositions : toujours appeler le dernier onSeek (synchronisation à jour).
    val seek by rememberUpdatedState(onSeek)
    Column(modifier.fillMaxWidth()) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(Touch.min)
                .semantics {
                    contentDescription = "Barre de lecture"
                    stateDescription = state
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                    setProgress { seek(it.coerceIn(0f, 1f)); true }
                    customActions = marks.map { mk ->
                        CustomAccessibilityAction("Aller à : ${mk.label}") { seek(mk.fraction); true }
                    }
                }
                .pointerInput(marks) {
                    val pad = inset.toPx()
                    val snap = 16.dp.toPx()
                    fun frac(x: Float) = ((x - pad) / (size.width - 2 * pad)).coerceIn(0f, 1f)
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        var dragged = false
                        var x = down.position.x
                        seek(frac(x))
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            if (ch.positionChange() != Offset.Zero) {
                                dragged = true
                                x = ch.position.x
                                seek(frac(x))
                            }
                            ch.consume()
                        }
                        if (!dragged) {
                            val w = size.width - 2 * pad
                            marks.minByOrNull { abs(pad + it.fraction * w - x) }
                                ?.takeIf { abs(pad + it.fraction * w - x) <= snap }
                                ?.let { seek(it.fraction) }
                        }
                    }
                },
        ) {
            val pad = inset.toPx()
            val cy = size.height / 2
            val w = size.width - 2 * pad
            val bar = 4.dp.toPx()
            val x = pad + fraction.coerceIn(0f, 1f) * w
            drawLine(Ui.Line, Offset(pad, cy), Offset(pad + w, cy), bar, StrokeCap.Round)
            drawLine(Ui.Ink2, Offset(pad, cy), Offset(x, cy), bar, StrokeCap.Round)
            val half = 8.dp.toPx()
            for (mk in marks) {
                val mx = pad + mk.fraction * w
                drawLine(Ui.Ink3, Offset(mx, cy - half), Offset(mx, cy + half), 1.dp.toPx())
            }
            drawCircle(Ui.Accent, 12.dp.toPx(), Offset(x, cy))
        }
        if (marks.isNotEmpty()) {
            MarkLabels(marks, current, inset)
        }
    }
}

/** Libellés des repères centrés sous leur trait ; un libellé qui chevauche le précédent passe à la ligne suivante. */
@Composable
private fun MarkLabels(marks: List<TimelineMark>, current: Int, inset: androidx.compose.ui.unit.Dp) {
    Layout(
        content = {
            marks.forEachIndexed { i, mk -> Label(mk.label, color = if (i == current) Ui.Ink else Ui.Ink3) }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val width = constraints.maxWidth
        val pad = inset.roundToPx()
        val gap = Space.s8.roundToPx()
        val rowGap = 4.dp.roundToPx()
        val rowEnds = mutableListOf<Int>()
        val placed = placeables.mapIndexed { i, p ->
            val cx = pad + (marks[i].fraction * (width - 2 * pad)).toInt()
            val x = (cx - p.width / 2).coerceIn(0, (width - p.width).coerceAtLeast(0))
            var row = rowEnds.indexOfFirst { it + gap <= x }
            if (row < 0) {
                rowEnds += 0
                row = rowEnds.size - 1
            }
            rowEnds[row] = x + p.width
            Triple(p, x, row)
        }
        val lineH = placeables.maxOfOrNull { it.height } ?: 0
        val height = if (rowEnds.isEmpty()) 0 else rowEnds.size * lineH + (rowEnds.size - 1) * rowGap
        layout(width, height) {
            for ((p, x, row) in placed) p.place(x, row * (lineH + rowGap))
        }
    }
}

/**
 * Commandes de lecture : image précédente, lecture / pause, image suivante, avec [trailing] à droite
 * (position dans la prise), puis la vitesse sur toute la largeur (segmenté, valeur active en accent).
 */
@Composable
fun Transport(
    playing: Boolean,
    onToggle: () -> Unit,
    onStep: (Int) -> Unit,
    speedIndex: Int,
    onSpeed: (Int) -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.s8)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s8), verticalAlignment = Alignment.CenterVertically) {
            IconAction(Lucide.StepBack, "Image précédente", { onStep(-1) }, tint = Ui.Ink)
            IconAction(
                if (playing) Lucide.Pause else Lucide.Play,
                if (playing) "Pause" else "Lecture",
                onToggle,
                tint = Ui.Ink,
                size = Touch.key,
            )
            IconAction(Lucide.StepForward, "Image suivante", { onStep(1) }, tint = Ui.Ink)
            trailing()
        }
        Segmented(
            options = SpeedLabels,
            selected = speedIndex,
            onSelect = onSpeed,
            accentActive = true,
            labels = SpeedDescriptions,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
