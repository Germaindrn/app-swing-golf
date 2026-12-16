package app.swinggolf.ui.review

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.swinggolf.data.Analysis
import app.swinggolf.data.BallPoint
import app.swinggolf.data.ClipMeta
import app.swinggolf.data.DrawKind
import app.swinggolf.data.Drawing
import app.swinggolf.data.NPoint
import app.swinggolf.data.PoseFrame
import app.swinggolf.ui.Ui
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Phases du swing, dans l'ordre : clé dans Analysis.phases et libellé du repère. */
enum class SwingPhase(val key: String, val label: String) {
    ADDRESS("address", "Adresse"),
    TAKEAWAY("takeaway", "Montée"),
    TOP("top", "Sommet"),
    IMPACT("impact", "Impact"),
    FINISH("finish", "Finish"),
}

/** Phases réellement mesurées sur cette prise (une analyse ancienne n'a pas la montée). */
fun Analysis.phaseFrames(): List<Pair<SwingPhase, Int>> = SwingPhase.entries.mapNotNull { p ->
    (phases[p.key] ?: impactIndex.takeIf { p == SwingPhase.IMPACT })?.let { p to it }
}

/** Durées mesurées entre adresse, sommet et impact. */
class SwingTiming(val backS: Double, val downS: Double) {
    val ratio get() = backS / downS
    val totalS get() = backS + downS
}

fun Analysis.timing(m: ClipMeta): SwingTiming? {
    val a = phases["address"] ?: return null
    val t = phases["top"] ?: return null
    val i = phases["impact"] ?: impactIndex ?: return null
    fun s(k: Int) = m.ptsUs[k.coerceIn(0, m.frameCount - 1)] / 1e6
    val back = s(t) - s(a)
    val down = s(i) - s(t)
    return if (back > 0 && down > 0) SwingTiming(back, down) else null
}

/** Trait des calques posés sur la vidéo : 1,5 dp. */
private val StrokeW = 1.5.dp

private fun Size.at(x: Double, y: Double) = Offset(x.toFloat() * width, y.toFloat() * height)
private fun Size.at(p: NPoint) = Offset(p.x * width, p.y * height)

private fun DrawScope.polyline(points: List<Offset>, color: Color, dashed: Boolean) {
    if (points.size < 2) return
    val path = Path().apply {
        moveTo(points[0].x, points[0].y)
        for (k in 1 until points.size) lineTo(points[k].x, points[k].y)
    }
    val w = StrokeW.toPx()
    val effect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx())) else null
    drawPath(path, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = effect))
}

/**
 * Balle : position au repos (cercle), points suivis jusqu'à l'image courante (trait plein),
 * puis vol prédit (pointillés), seulement si le vol a vraiment été mesuré.
 * Le vol prédit se dévoile pendant la lecture, sur 1,5 s au plus.
 */
fun DrawScope.drawBallTrack(a: Analysis, m: ClipMeta, frame: Int, playing: Boolean) {
    val impact = a.impactIndex
    val rest = a.ballRest
    val w = StrokeW.toPx()
    if (rest != null && frame < (impact ?: Int.MAX_VALUE)) {
        val dPx = (rest.d / m.displayW * size.width).toFloat()
        drawCircle(Ui.OnVideo, max(dPx * .8f, 6.dp.toPx()), size.at(rest.x, rest.y), style = Stroke(w))
    }

    val seen = a.track.filter { it.i <= frame }
    val anchored = if (rest != null && impact != null && frame >= impact) listOf(rest) + seen else seen
    polyline(anchored.map { size.at(it.x, it.y) }, Ui.OnVideo, dashed = false)
    seen.lastOrNull()?.let { drawCircle(Ui.OnVideo, 3.dp.toPx(), size.at(it.x, it.y)) }

    if (a.flight?.measured != true) return
    val origin: BallPoint = a.track.lastOrNull() ?: rest?.takeIf { impact != null } ?: return
    if (frame <= origin.i || a.tracer.isEmpty()) return
    val spanUs = min(1_500_000L, m.ptsUs.last() - m.ptsUs[origin.i])
    val reveal = if (!playing || spanUs <= 0) 1f
    else ((m.ptsUs[frame] - m.ptsUs[origin.i]).toFloat() / spanUs).coerceIn(0f, 1f)
    val count = ceil(reveal * a.tracer.size).toInt()
    polyline(listOf(size.at(origin.x, origin.y)) + a.tracer.take(count).map { size.at(it.first, it.second) }, Ui.OnVideo, dashed = true)
}

/** Segments du squelette (indices des points MediaPipe Pose). */
private val Bones = listOf(
    11 to 12, 11 to 13, 13 to 15, 12 to 14, 14 to 16,
    11 to 23, 12 to 24, 23 to 24,
    23 to 25, 25 to 27, 24 to 26, 26 to 28,
)
private val Joints = listOf(0) + (11..16) + (23..28)

/** Squelette de l'image la plus proche (le corps n'est calculé qu'une image sur deux). */
fun DrawScope.drawSkeleton(a: Analysis, frame: Int) {
    val p: PoseFrame = a.poseAt(frame)?.takeIf { abs(it.i - frame) <= 6 } ?: return
    if (p.lm.size < 33 * 3) return
    fun ok(k: Int) = p.vis(k) >= 0.3f
    fun pt(k: Int) = Offset(p.x(k) * size.width, p.y(k) * size.height)
    val bone = Ui.OnVideo.copy(alpha = .85f)
    val w = StrokeW.toPx()
    for ((i, j) in Bones) if (ok(i) && ok(j)) drawLine(bone, pt(i), pt(j), w, StrokeCap.Round)
    if (ok(0) && ok(11) && ok(12)) drawLine(bone, pt(0), (pt(11) + pt(12)) / 2f, w, StrokeCap.Round)
    for (k in Joints) if (ok(k)) drawCircle(Ui.OnVideo, 2.5.dp.toPx(), pt(k))
}

/** Dessins de l'utilisateur : trait clair 1,5 dp, l'élément sélectionné en accent avec ses poignées. */
fun DrawScope.drawUserDrawings(list: List<Drawing>, selected: Long?, pending: Drawing?) {
    for (d in list) drawOne(d, if (d.id == selected) Ui.Accent else Ui.OnVideo, handles = d.id == selected)
    pending?.let { drawOne(it, Ui.Accent, handles = true) }
}

private fun DrawScope.drawOne(d: Drawing, color: Color, handles: Boolean) {
    val w = StrokeW.toPx()
    val pts = d.pts.map { size.at(it) }
    when (d.kind) {
        DrawKind.LINE -> if (pts.size >= 2) drawLine(color, pts[0], pts[1], w, StrokeCap.Round)
        DrawKind.CIRCLE -> if (pts.size >= 2) drawCircle(color, (pts[1] - pts[0]).getDistance(), pts[0], style = Stroke(w))
        DrawKind.ANGLE -> {
            if (pts.size >= 2) drawLine(color, pts[1], pts[0], w, StrokeCap.Round)
            if (pts.size >= 3) {
                drawLine(color, pts[1], pts[2], w, StrokeCap.Round)
                // Arc au sommet, du premier au second côté, par le plus court.
                val r = 24.dp.toPx()
                val a0 = Math.toDegrees(atan2((pts[0].y - pts[1].y).toDouble(), (pts[0].x - pts[1].x).toDouble())).toFloat()
                val a1 = Math.toDegrees(atan2((pts[2].y - pts[1].y).toDouble(), (pts[2].x - pts[1].x).toDouble())).toFloat()
                var sweep = a1 - a0
                while (sweep > 180f) sweep -= 360f
                while (sweep < -180f) sweep += 360f
                val shortest = min(r, min(hypot(pts[0].x - pts[1].x, pts[0].y - pts[1].y), hypot(pts[2].x - pts[1].x, pts[2].y - pts[1].y)) * .5f)
                drawArc(
                    color, a0, sweep, useCenter = false,
                    topLeft = pts[1] - Offset(shortest, shortest),
                    size = Size(shortest * 2, shortest * 2),
                    style = Stroke(w),
                )
            }
        }
    }
    if (handles) {
        val hr = 6.dp.toPx()
        // Pour le cercle, seul le centre est une poignée visible ; le bord se règle en touchant le contour.
        val shown = if (d.kind == DrawKind.CIRCLE) pts.take(1) else pts
        for (p in shown) {
            drawCircle(Ui.Scrim, hr, p)
            drawCircle(color, hr, p, style = Stroke(w))
        }
    }
}
