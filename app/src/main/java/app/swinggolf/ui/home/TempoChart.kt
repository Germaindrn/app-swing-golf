package app.swinggolf.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.swinggolf.ui.Label
import app.swinggolf.ui.Space
import app.swinggolf.ui.Typo
import app.swinggolf.ui.Ui
import app.swinggolf.ui.fmt
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor

/** Point du graphique : une séance, son tempo moyen. */
data class TempoPoint(val ms: Long, val tempo: Double)

/**
 * Tempo moyen par séance, de la plus ancienne (à gauche) à la plus récente.
 * Une seule série en accent, grille et axes en neutres, seule la dernière valeur est écrite.
 */
@Composable
fun TempoChart(points: List<TempoPoint>, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val tick = Typo.tabular(Typo.label).copy(color = Ui.Ink3)
    val value = Typo.tabular(Typo.label).copy(color = Ui.Ink)
    val (lo, hi, step) = remember(points) { scale(points.minOf { it.tempo }, points.maxOf { it.tempo }) }
    val summary = "Tempo moyen par séance : ${tempoText(points.first().tempo)} le ${shortDayLabel(points.first().ms)}, " +
        "${tempoText(points.last().tempo)} lors de la dernière séance, ${points.size} séances."

    Column(modifier.fillMaxWidth().padding(horizontal = Space.s24)) {
        Label("Tempo moyen, ${points.size} dernières séances")
        Box(Modifier.height(Space.s16))
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(Space.s64 * 2 + Space.s32)
                .clearAndSetSemantics { contentDescription = summary },
        ) {
            val ticks = generateSequence(lo) { it + step }.takeWhile { it <= hi + 1e-6 }.toList()
            val tickText = ticks.map { measurer.measure(fmt(it), tick) }
            val first = measurer.measure(shortDayLabel(points.first().ms).uppercase(Locale.FRANCE), tick)
            val last = measurer.measure(shortDayLabel(points.last().ms).uppercase(Locale.FRANCE), tick)
            val gap = Space.s8.toPx()
            val left = tickText.maxOf { it.size.width } + gap * 2
            val top = tickText.first().size.height / 2f + value.fontSize.toPx()
            val bottom = size.height - first.size.height - gap
            val right = size.width - gap
            fun y(v: Double) = (bottom - (v - lo) / (hi - lo) * (bottom - top)).toFloat()
            val pad = Space.s8.toPx()
            fun x(i: Int) = if (points.size == 1) (left + right) / 2 else left + pad + i * (right - left - 2 * pad) / (points.size - 1)

            // Grille et graduations : 1 px, couleur line.
            ticks.forEachIndexed { k, t ->
                val yy = y(t)
                drawLine(Ui.Line, Offset(left, yy), Offset(size.width, yy), 1.dp.toPx())
                val tt = tickText[k]
                drawText(tt, topLeft = Offset(left - gap - tt.size.width, yy - tt.size.height / 2f))
            }
            drawText(first, topLeft = Offset(x(0), bottom + gap))
            if (points.size > 1) drawText(last, topLeft = Offset(x(points.size - 1) - last.size.width, bottom + gap))

            // Série : trait 2 px, marqueurs 8 px avec un anneau de la couleur du fond.
            val path = Path()
            points.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(i), y(p.tempo)) else path.lineTo(x(i), y(p.tempo)) }
            drawPath(path, Ui.Accent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            points.forEachIndexed { i, p ->
                val c = Offset(x(i), y(p.tempo))
                drawCircle(Ui.Bg, 6.dp.toPx(), c)
                drawCircle(Ui.Accent, 4.dp.toPx(), c)
            }

            // Étiquette directe : la dernière valeur seulement.
            val lv = measurer.measure(fmt(points.last().tempo), value)
            val lc = Offset(x(points.size - 1), y(points.last().tempo))
            drawText(lv, topLeft = Offset((lc.x - lv.size.width / 2f).coerceAtMost(size.width - lv.size.width), lc.y - gap - lv.size.height))
        }
    }
}

/** Bornes arrondies au demi-point, au moins un point d'écart, graduations tous les 0,5 ou 1. */
private fun scale(min: Double, max: Double): Triple<Double, Double, Double> {
    var lo = floor(min * 2) / 2
    var hi = ceil(max * 2) / 2
    if (hi - lo < 1.0) {
        val mid = (lo + hi) / 2
        lo = floor((mid - .5) * 2) / 2
        hi = lo + 1.0
    }
    return Triple(lo, hi, if (hi - lo <= 2.0) .5 else 1.0)
}
