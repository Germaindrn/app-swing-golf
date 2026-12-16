package app.swinggolf.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot

/** Outils de dessin de la revue. */
enum class DrawKind { LINE, ANGLE, CIRCLE }

/** Point normalisé (0–1) dans l'image droite de la vidéo. */
data class NPoint(val x: Float, val y: Float)

/**
 * Élément dessiné par l'utilisateur sur une prise.
 * LINE : [a, b]. ANGLE : [a, sommet, b]. CIRCLE : [centre, point du bord].
 */
data class Drawing(val id: Long, val kind: DrawKind, val pts: List<NPoint>) {
    val complete get() = pts.size == when (kind) {
        DrawKind.ANGLE -> 3
        else -> 2
    }

    /**
     * Angle mesuré, en degrés, avec le vrai rapport largeur / hauteur de l'image ([w] × [h] pixels) :
     * ANGLE → angle au sommet ; LINE → écart à la verticale (0–90°) ; CIRCLE → null.
     */
    fun angleDeg(w: Int, h: Int): Double? {
        if (!complete) return null
        fun vx(a: NPoint, b: NPoint) = (b.x - a.x).toDouble() * w
        fun vy(a: NPoint, b: NPoint) = (b.y - a.y).toDouble() * h
        return when (kind) {
            DrawKind.LINE -> {
                val dx = vx(pts[0], pts[1])
                val dy = vy(pts[0], pts[1])
                if (dx == 0.0 && dy == 0.0) null else Math.toDegrees(atan2(abs(dx), abs(dy)))
            }
            DrawKind.ANGLE -> {
                val ux = vx(pts[1], pts[0]); val uy = vy(pts[1], pts[0])
                val wx = vx(pts[1], pts[2]); val wy = vy(pts[1], pts[2])
                val n = hypot(ux, uy) * hypot(wx, wy)
                if (n == 0.0) null else Math.toDegrees(acos(((ux * wx + uy * wy) / n).coerceIn(-1.0, 1.0)))
            }
            DrawKind.CIRCLE -> null
        }
    }
}

/** Dessins d'une prise, rangés à côté de la vidéo : <id>.draw.json. */
object Drawings {
    private fun file(store: ClipStore, id: String) = File(store.video(id).parentFile, "$id.draw.json")

    fun load(store: ClipStore, id: String): List<Drawing> = runCatching {
        val a = JSONArray(file(store, id).readText())
        (0 until a.length()).map { k ->
            val o = a.getJSONObject(k)
            val p = o.getJSONArray("p")
            Drawing(
                id = o.getLong("id"),
                kind = DrawKind.valueOf(o.getString("kind")),
                pts = (0 until p.length() / 2).map { NPoint(p.getDouble(it * 2).toFloat(), p.getDouble(it * 2 + 1).toFloat()) },
            )
        }.filter { it.complete }
    }.getOrDefault(emptyList())

    fun save(store: ClipStore, id: String, list: List<Drawing>) {
        val f = file(store, id)
        if (list.isEmpty()) {
            f.delete()
            return
        }
        val a = JSONArray(list.map { d ->
            JSONObject()
                .put("id", d.id)
                .put("kind", d.kind.name)
                .put("p", JSONArray(d.pts.flatMap { listOf(r4(it.x), r4(it.y)) }))
        })
        f.writeText(a.toString())
    }

    fun delete(store: ClipStore, id: String) {
        file(store, id).delete()
    }

    private fun r4(v: Float) = Math.round(v * 10000.0) / 10000.0
}
