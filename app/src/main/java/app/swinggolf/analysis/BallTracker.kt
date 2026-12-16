package app.swinggolf.analysis

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Balle possible au repos : centre et diamètre en pixels de l'image droite. */
data class Candidate(val x: Double, val y: Double, val d: Double, val score: Double)

/** Point de balle détecté en vol, en pixels de l'image droite. */
data class Seen(val i: Int, val x: Double, val y: Double, val d: Double)

object BallTracker {

    // ---------- 1. Balles au repos sur la première image ----------

    /**
     * Cherche les petits objets ronds, clairs et peu colorés dans la moitié basse de l'image.
     * hint : position donnée à la main (pixels), pour ne chercher qu'autour.
     */
    fun findCandidates(f: YuvFrame, hint: Pair<Double, Double>?): List<Candidate> {
        val w = f.w
        val h = f.h
        val step = 2
        val x0: Int
        val x1: Int
        val y0: Int
        val y1: Int
        if (hint != null) {
            val r = (0.07 * w).toInt()
            x0 = (hint.first.toInt() - r).coerceAtLeast(0); x1 = (hint.first.toInt() + r).coerceAtMost(w - 1)
            y0 = (hint.second.toInt() - r).coerceAtLeast(0); y1 = (hint.second.toInt() + r).coerceAtMost(h - 1)
        } else {
            x0 = (0.04 * w).toInt(); x1 = (0.96 * w).toInt()
            y0 = (0.30 * h).toInt(); y1 = (0.98 * h).toInt()
        }
        val gw = (x1 - x0) / step + 1
        val gh = (y1 - y0) / step + 1
        val lum = IntArray(gw * gh)
        for (j in 0 until gh) for (i in 0 until gw) lum[j * gw + i] = f.lum(x0 + i * step, y0 + j * step)

        // Seuil : nettement au-dessus de la luminosité typique de la zone.
        val sorted = lum.copyOf().also { it.sort() }
        val median = sorted[sorted.size / 2]
        val p995 = sorted[(sorted.size * 0.995).toInt().coerceAtMost(sorted.size - 1)]
        val thr = if (hint != null) (median + (p995 - median) * 0.5).toInt() else max(140, median + 45)

        val mask = BooleanArray(gw * gh)
        for (j in 0 until gh) for (i in 0 until gw) {
            val k = j * gw + i
            mask[k] = lum[k] >= thr && f.chroma(x0 + i * step, y0 + j * step) < 45
        }
        val out = mutableListOf<Candidate>()
        for (c in components(mask, gw, gh)) {
            val area = c.count * step * step.toDouble()
            val bw = (c.maxX - c.minX + 1) * step
            val bh = (c.maxY - c.minY + 1) * step
            val d = 2 * sqrt(area / PI)
            if (d < 5 || d > 70) continue
            val aspect = bw.toDouble() / bh
            if (aspect < 0.5 || aspect > 2.0) continue
            val fill = area / (bw * bh)
            if (fill < 0.4) continue
            val cx = x0 + c.sumX.toDouble() / c.count * step
            val cy = y0 + c.sumY.toDouble() / c.count * step
            val contrast = contrast(f, cx, cy, d)
            if (contrast < 25) continue
            out += refine(f, Candidate(cx, cy, d, contrast * fill))
        }
        if (out.isEmpty() && hint != null) out += Candidate(hint.first, hint.second, 0.016 * w, 1.0)
        return out.sortedByDescending { it.score }.take(12)
    }

    /**
     * Mesure plus fine à pleine résolution : la distance de la balle se déduit de son diamètre,
     * donc 1 px d'erreur sur 18 px fausse la vitesse de 5 %.
     */
    private fun refine(f: YuvFrame, c: Candidate): Candidate {
        val r = (c.d * 1.3).toInt() + 2
        val cx = c.x.roundToInt()
        val cy = c.y.roundToInt()
        val inner = lumAt(f, c.x, c.y)
        var ring = 0.0
        for (k in 0 until 16) ring += lumAt(f, c.x + 1.4 * c.d * cos(k * PI / 8), c.y + 1.4 * c.d * sin(k * PI / 8))
        val thr = (inner + ring / 16) / 2
        var n = 0
        var sx = 0.0
        var sy = 0.0
        for (y in cy - r..cy + r) for (x in cx - r..cx + r) {
            if (x < 0 || y < 0 || x >= f.w || y >= f.h) continue
            if (hypot((x - c.x), (y - c.y)) > r) continue
            if (f.lum(x, y) >= thr) { n++; sx += x; sy += y }
        }
        if (n < 8) return c
        return c.copy(x = sx / n, y = sy / n, d = 2 * sqrt(n / PI))
    }

    /** Luminosité du centre moins celle d'un anneau autour : grand si une balle claire est là. */
    fun contrast(f: YuvFrame, cx: Double, cy: Double, d: Double): Double {
        var inner = 0.0
        var n = 0
        val r0 = d * 0.25
        for (dy in -1..1) for (dx in -1..1) {
            inner += lumAt(f, cx + dx * r0, cy + dy * r0); n++
        }
        inner /= n
        var ring = 0.0
        val r1 = d * 1.25
        for (k in 0 until 16) {
            val a = k * PI / 8
            ring += lumAt(f, cx + r1 * cos(a), cy + r1 * sin(a))
        }
        ring /= 16
        return inner - ring
    }

    private fun lumAt(f: YuvFrame, x: Double, y: Double): Int =
        f.lum(x.roundToInt().coerceIn(0, f.w - 1), y.roundToInt().coerceIn(0, f.h - 1))

    // ---------- 2. Instant de l'impact ----------

    /**
     * La balle frappée est celle dont le contraste chute d'un coup et reste bas : elle a quitté sa place.
     * contrasts : une série par candidat, NaN avant l'image où il a été repéré.
     * Renvoie (indice du candidat, image de l'impact), ou null.
     */
    fun findImpact(contrasts: List<FloatArray>, frames: Int, triggerIndex: Int, fps: Int): Pair<Int, Int>? {
        var best: Triple<Int, Int, Double>? = null
        val hold = (fps * 0.25).toInt().coerceAtLeast(10)
        for ((ci, c) in contrasts.withIndex()) {
            val n = min(frames, c.size)
            val s = (0 until n).firstOrNull { !c[it].isNaN() } ?: continue
            if (n - s < hold * 2) continue
            val base = c.copyOfRange(s, s + max(hold, (n - s) / 3)).sorted().let { it[it.size / 2] }
            if (base < 18) continue
            var impact = -1
            for (t in s + 1 until n - hold) {
                if (c[t] > base * 0.45) continue
                // Au moins 80 % des images suivantes sans balle, et elle ne revient pas jusqu'à la fin.
                val after = (t until min(n, t + hold)).count { c[it] < base * 0.5 }
                val rest = (t until n).count { c[it] < base * 0.55 }
                if (after >= hold * 0.8 && rest >= (n - t) * 0.8) {
                    impact = t
                    break
                }
            }
            if (impact < 0) continue
            val score = if (triggerIndex >= 0) -abs(impact - triggerIndex).toDouble() else base.toDouble()
            if (best == null || score > best.third) best = Triple(ci, impact, score)
        }
        return best?.let { it.first to it.second }
    }

    // ---------- 3. Suivi en vol ----------

    /** Suivi image par image ; à appeler avec chaque image après l'impact, dans l'ordre. */
    class Follower(private val rest: Candidate, private val impact: Int, private val w: Int, private val h: Int) {
        val seen = mutableListOf<Seen>()
        private var prev: ByteArray? = null
        private var roiX0 = 0
        private var roiY0 = 0
        private var roiW = 0
        private var roiH = 0
        private var misses = 0
        var done = false
            private set

        init {
            // Zone où la balle peut se trouver : au-dessus d'elle, assez large pour un départ à gauche ou à droite.
            roiX0 = (rest.x - 0.45 * w).toInt().coerceAtLeast(0)
            val x1 = (rest.x + 0.45 * w).toInt().coerceAtMost(w - 1)
            roiY0 = 0
            val y1 = (rest.y + 2 * rest.d).toInt().coerceAtMost(h - 1)
            roiW = x1 - roiX0 + 1
            roiH = y1 - roiY0 + 1
        }

        fun feed(i: Int, f: YuvFrame) {
            if (done) return
            val cur = ByteArray(roiW * roiH)
            for (j in 0 until roiH) {
                val yy = roiY0 + j
                for (k in 0 until roiW) cur[j * roiW + k] = f.lum(roiX0 + k, yy).toByte()
            }
            val p = prev
            prev = cur
            if (p == null || i <= impact) return
            val k = i - impact

            val last = seen.lastOrNull()
            val dExp: Double
            val pred: Pair<Double, Double>
            val radius: Double
            if (last == null) {
                // Premières images : la balle monte depuis sa position de repos.
                dExp = rest.d
                pred = rest.x to rest.y - 1.3 * rest.d * k
                radius = rest.d * (2.5 + 1.5 * k)
                if (k > 6) { done = true; return }
            } else {
                val gap = i - last.i
                val before = seen.getOrNull(seen.size - 2)
                val vx: Double
                val vy: Double
                if (before != null) {
                    vx = (last.x - before.x) / (last.i - before.i); vy = (last.y - before.y) / (last.i - before.i)
                } else {
                    vx = (last.x - rest.x) / (last.i - impact); vy = (last.y - rest.y) / (last.i - impact)
                }
                dExp = last.d * Math.pow(0.97, gap.toDouble())
                pred = last.x + vx * gap to last.y + vy * gap
                radius = max(2.5 * last.d, 0.6 * hypot(vx, vy) * gap + 2 * last.d)
            }
            if (dExp < 1.5 || pred.second < -radius || pred.first < -radius || pred.first > w + radius) { done = true; return }

            val best = detect(cur, p, pred, radius, dExp, last)
            if (best != null) {
                seen += Seen(i, best.first, best.second, best.third)
                misses = 0
            } else if (last != null && ++misses > 5) {
                done = true
            }
        }

        private fun detect(cur: ByteArray, prev: ByteArray, pred: Pair<Double, Double>, radius: Double, dExp: Double, last: Seen?): Triple<Double, Double, Double>? {
            val wx0 = (pred.first - radius - roiX0).toInt().coerceAtLeast(0)
            val wx1 = (pred.first + radius - roiX0).toInt().coerceAtMost(roiW - 1)
            val wy0 = (pred.second - radius - roiY0).toInt().coerceAtLeast(0)
            val wy1 = (pred.second + radius - roiY0).toInt().coerceAtMost(roiH - 1)
            if (wx1 <= wx0 || wy1 <= wy0) return null
            val gw = wx1 - wx0 + 1
            val gh = wy1 - wy0 + 1
            val mask = BooleanArray(gw * gh)
            for (j in 0 until gh) for (k in 0 until gw) {
                val o = (wy0 + j) * roiW + wx0 + k
                val diff = (cur[o].toInt() and 0xFF) - (prev[o].toInt() and 0xFF)
                mask[j * gw + k] = abs(diff) >= 22
            }
            var best: Triple<Double, Double, Double>? = null
            var bestScore = Double.MAX_VALUE
            for (c in components(mask, gw, gh)) {
                if (c.count < 3) continue
                val bw = c.maxX - c.minX + 1
                val bh = c.maxY - c.minY + 1
                val aspect = max(bw, bh).toDouble() / min(bw, bh)
                if (aspect > 3.5) continue
                val dArea = 2 * sqrt(c.count / PI)
                // Une traînée de mouvement allonge la tache : le petit côté donne mieux le diamètre.
                val d = if (aspect > 1.4) min(bw, bh).toDouble() else dArea
                if (d < dExp * 0.35 || d > dExp * 2.2) continue
                val x = roiX0 + wx0 + c.sumX.toDouble() / c.count
                val y = roiY0 + wy0 + c.sumY.toDouble() / c.count
                // La tache laissée à l'ancienne position n'est pas la balle.
                if (last != null && hypot(x - last.x, y - last.y) < 0.6 * last.d) continue
                val score = hypot(x - pred.first, y - pred.second) / radius + 0.5 * abs(ln(d / dExp))
                if (score < bestScore) {
                    bestScore = score
                    best = Triple(x, y, d)
                }
            }
            return if (bestScore <= 1.3) best else null
        }
    }

    // ---------- outils ----------

    class Comp {
        var count = 0
        var sumX = 0L
        var sumY = 0L
        var minX = Int.MAX_VALUE
        var maxX = -1
        var minY = Int.MAX_VALUE
        var maxY = -1
    }

    /** Composantes connexes (8 voisins) d'un masque, sans récursion. */
    fun components(mask: BooleanArray, w: Int, h: Int): List<Comp> {
        val seen = BooleanArray(mask.size)
        val out = mutableListOf<Comp>()
        val stack = IntArray(mask.size)
        for (start in mask.indices) {
            if (!mask[start] || seen[start]) continue
            val c = Comp()
            var sp = 0
            stack[sp++] = start
            seen[start] = true
            while (sp > 0) {
                val p = stack[--sp]
                val x = p % w
                val y = p / w
                c.count++; c.sumX += x; c.sumY += y
                if (x < c.minX) c.minX = x
                if (x > c.maxX) c.maxX = x
                if (y < c.minY) c.minY = y
                if (y > c.maxY) c.maxY = y
                if (c.count > 20000) continue
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = x + dx
                    val ny = y + dy
                    if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
                    val q = ny * w + nx
                    if (mask[q] && !seen[q]) {
                        seen[q] = true
                        stack[sp++] = q
                    }
                }
            }
            out += c
        }
        return out
    }
}
