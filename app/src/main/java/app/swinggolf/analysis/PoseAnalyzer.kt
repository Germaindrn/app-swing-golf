package app.swinggolf.analysis

import android.content.Context
import android.graphics.Bitmap
import app.swinggolf.data.ClipMeta
import app.swinggolf.data.Grade
import app.swinggolf.data.Metric
import app.swinggolf.data.PoseFrame
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import java.util.Locale
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Runs MediaPipe Pose Landmarker (VIDEO mode) on display-oriented bitmaps. */
class PoseRunner(private val ctx: Context) : AutoCloseable {
    private var onGpu = true
    private var landmarker: PoseLandmarker = try {
        create(Delegate.GPU)
    } catch (e: Exception) {
        onGpu = false
        create(Delegate.CPU)
    }
    private var lastTs = Long.MIN_VALUE

    private fun create(delegate: Delegate): PoseLandmarker {
        val base = BaseOptions.builder()
            .setModelAssetPath(MODEL)
            .setDelegate(delegate)
            .build()
        val opts = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(base)
            .setRunningMode(RunningMode.VIDEO)
            .setNumPoses(1)
            .setMinPoseDetectionConfidence(0.5f)
            .setMinPosePresenceConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .build()
        return PoseLandmarker.createFromOptions(ctx, opts)
    }

    /** 33 landmarks as FloatArray(99): x, y (normalized 0..1 in the bitmap), visibility. null if no person. */
    fun detect(bmp: Bitmap, timestampMs: Long): FloatArray? {
        val ts = if (timestampMs <= lastTs) lastTs + 1 else timestampMs
        lastTs = ts
        // Pas de close() sur l'MPImage : il recyclerait le bitmap, qui appartient à l'appelant.
        val img = BitmapImageBuilder(bmp).build()
        val result = try {
            landmarker.detectForVideo(img, ts)
        } catch (e: Exception) {
            if (!onGpu) throw e
            // Certains GPU acceptent la création mais échouent à l'inférence : on repasse sur CPU.
            landmarker.close()
            onGpu = false
            landmarker = create(Delegate.CPU)
            landmarker.detectForVideo(img, ts)
        }
        val pose = result.landmarks().firstOrNull()?.takeIf { it.size >= 33 } ?: return null
        val out = FloatArray(99)
        for (k in 0 until 33) {
            val p = pose[k]
            out[k * 3] = p.x()
            out[k * 3 + 1] = p.y()
            out[k * 3 + 2] = p.visibility().orElse(0f)
        }
        return out
    }

    override fun close() = landmarker.close()

    private companion object {
        const val MODEL = "pose_landmarker_full.task"
    }
}

object PoseMetrics {
    data class Result(val phases: Map<String, Int>, val metrics: List<Metric>)

    // Rôles des points, écrits pour un droitier (gauche = côté cible). Pour un gaucher, body() échange les côtés.
    private const val NOSE = 0
    private const val L_SHOULDER = 11
    private const val R_SHOULDER = 12
    private const val L_ELBOW = 13
    private const val L_WRIST = 15
    private const val R_WRIST = 16
    private const val L_HIP = 23
    private const val R_HIP = 24
    private const val R_KNEE = 26
    private const val R_ANKLE = 28

    private data class Pt(val x: Double, val y: Double)

    /** Points d'une image en pixels de l'image droite, ramenés à un golfeur droitier (balle vers +X). */
    private class Body(val x: DoubleArray, val y: DoubleArray, val v: DoubleArray) {
        fun pt(k: Int) = Pt(x[k], y[k])
        fun mid(a: Int, b: Int) = Pt((x[a] + x[b]) / 2, (y[a] + y[b]) / 2)
        val hands get() = mid(L_WRIST, R_WRIST)
        fun visible(vararg k: Int) = k.all { v[it] >= 0.5 }
    }

    private val notDetected = Result(
        emptyMap(),
        listOf(Metric("Corps", "—", Grade.INFO, "Golfeur non détecté : cadre tout le corps, de profil")),
    )

    fun compute(frames: List<PoseFrame>, meta: ClipMeta, impactIndex: Int?): Result {
        if (frames.size < 10 || meta.frameCount == 0) return notDetected
        val h = meta.displayH.toDouble()
        val bodies = frames.map { body(it, meta) }

        // Série des mains (milieu des poignets), seulement là où les poignets sont assez visibles.
        val hv = bodies.indices.filter { (bodies[it].v[L_WRIST] + bodies[it].v[R_WRIST]) / 2 >= 0.3 }
        if (hv.size < 10) return notDetected
        val n = hv.size
        val ts = DoubleArray(n) { time(meta, frames[hv[it]].i) }
        val hx = smooth(DoubleArray(n) { bodies[hv[it]].hands.x })
        val hy = smooth(DoubleArray(n) { bodies[hv[it]].hands.y })
        val speed = DoubleArray(n) { j ->
            val a = max(j - 1, 0)
            val b = min(j + 1, n - 1)
            val dt = ts[b] - ts[a]
            if (dt > 0) hypot(hx[b] - hx[a], hy[b] - hy[a]) / dt else 0.0
        }
        val frameOf = { j: Int -> frames[hv[j]].i }
        /** Meilleur échantillon (plus petite clé) dont le temps est dans [from, to]. */
        fun pick(from: Double, to: Double, key: (Int) -> Double) =
            (0 until n).filter { ts[it] in from..to }.minByOrNull(key)

        // Impact : celui de la balle, sinon le point bas des mains juste après le sommet.
        // Sans balle, le sommet provisoire est cherché avant le pic de vitesse des mains (en pleine descente).
        val jImp = if (impactIndex != null) {
            (0 until n).minBy { abs(frameOf(it) - impactIndex) }
        } else {
            val peak = speed.indices.maxBy { speed[it] }
            val top0 = pick(ts[peak] - 1.6, ts[peak]) { hy[it] } ?: peak
            pick(ts[top0], ts[top0] + 0.5) { -hy[it] } ?: peak
        }
        val impactFrame = impactIndex ?: frameOf(jImp)
        val tImp = time(meta, impactFrame)

        val jTop = pick(tImp - 1.6, tImp - 0.12) { hy[it] } ?: (0 until jImp).minByOrNull { hy[it] }
        if (jTop == null || jTop == 0) {
            return Result(
                mapOf("impact" to impactFrame),
                listOf(Metric("Corps", "—", Grade.INFO, "La montée n'est pas dans la vidéo : déclenche l'enregistrement plus tôt")),
            )
        }

        // Adresse : en remontant depuis le sommet, mains à hauteur d'impact et presque immobiles.
        val jAddr = (jTop - 1 downTo 0).firstOrNull { abs(hy[it] - hy[jImp]) < 0.05 * h && speed[it] < 0.35 * h }
            ?: (0 until jTop).maxBy { hy[it] }
        val jFin = (jImp + 1 until n).firstOrNull { ts[it] >= tImp + 0.2 && speed[it] < 0.3 * h } ?: (n - 1)

        val addrFrame = frameOf(jAddr)
        val topFrame = frameOf(jTop)

        val bA = bodyAt(frames, bodies, addrFrame)
        val bT = bodyAt(frames, bodies, topFrame)
        val bI = bodyAt(frames, bodies, impactFrame)
        // Échelle : le tronc (milieu des épaules → milieu des hanches) mesure environ 50 cm.
        val torso = max(dist(bA.mid(L_SHOULDER, R_SHOULDER), bA.mid(L_HIP, R_HIP)), 1.0)

        val jTake = takeaway(hx, hy, jAddr, jTop, torso)
        val phases = buildMap {
            put("address", addrFrame)
            jTake?.let { put("takeaway", frameOf(it)) }
            put("top", topFrame)
            put("impact", impactFrame)
            put("finish", frameOf(jFin).coerceAtLeast(impactFrame))
        }
        val cm = { px: Double -> px / torso * 50 }
        val lead = if (meta.leftHanded) "droit" else "gauche"
        val trail = if (meta.leftHanded) "gauche" else "droit"

        val metrics = listOfNotNull(
            tempo(time(meta, topFrame) - time(meta, addrFrame), tImp - time(meta, topFrame)),
            head(cm(bI.x[NOSE] - bA.x[NOSE]), cm(bI.y[NOSE] - bA.y[NOSE])),
            spine(spineAngle(bA), spineAngle(bI)),
            hips(cm(bI.mid(L_HIP, R_HIP).x - bA.mid(L_HIP, R_HIP).x)),
            leadArm(bT, lead),
            trailKnee(bA, bT, trail),
            handsAtTop(cm(bT.y[R_SHOULDER] - bT.hands.y), trail),
        )
        return Result(phases, metrics)
    }

    /**
     * Montée (takeaway) : premier échantillon après l'adresse où les mains quittent nettement leur position.
     * « Nettement » : à plus de 15 % du tronc (≈ 7 cm) de la position d'adresse, sans y revenir avant le sommet.
     * On remonte ensuite au début de ce mouvement (mains encore à moins de 5 % du tronc, ≈ 2 cm).
     * Null si le mouvement n'est pas lisible entre l'adresse et le sommet.
     */
    private fun takeaway(hx: DoubleArray, hy: DoubleArray, jAddr: Int, jTop: Int, torso: Double): Int? {
        if (jTop - jAddr < 3) return null
        val disp = { j: Int -> hypot(hx[j] - hx[jAddr], hy[j] - hy[jAddr]) }
        val clear = 0.15 * torso
        val still = 0.05 * torso
        val jMove = (jAddr + 1 until jTop).firstOrNull { j -> (j until jTop).all { disp(it) > clear } } ?: return null
        val onset = (jMove downTo jAddr + 1).firstOrNull { disp(it - 1) <= still } ?: return null
        return onset.takeIf { it in (jAddr + 1) until jTop }
    }

    // ---------- Mesures ----------

    private fun tempo(back: Double, down: Double): Metric? {
        if (back <= 0 || down <= 0) return null
        val ratio = back / down
        return Metric(
            "Tempo",
            "${f1(ratio)} : 1",
            if (ratio in 2.5..3.6) Grade.OK else Grade.WARN,
            "montée ${f2(back)} s · descente ${f2(down)} s · les pros sont vers 3 : 1",
        )
    }

    /** dx > 0 vers la balle, dy > 0 vers le bas, en cm. */
    private fun head(dx: Double, dy: Double): Metric {
        val d = hypot(dx, dy)
        val horiz = if (dx >= 0) "vers la balle ${abs(dx).roundToInt()} cm" else "vers l'arrière ${abs(dx).roundToInt()} cm"
        val vert = if (dy >= 0) "vers le bas ${abs(dy).roundToInt()} cm" else "vers le haut ${abs(dy).roundToInt()} cm"
        return Metric(
            "Tête",
            "≈ ${d.roundToInt()} cm",
            grade(d, 6.0, 12.0),
            "Entre l'adresse et l'impact, ta tête bouge : $horiz, $vert",
        )
    }

    private fun spine(atAddress: Double, atImpact: Double): Metric {
        val delta = atImpact - atAddress
        val r = abs(delta).roundToInt()
        val g = grade(abs(delta), 5.0, 10.0)
        val detail = when {
            g == Grade.OK -> "Inclinaison du dos bien conservée jusqu'à l'impact (écart de $r°)"
            delta < 0 -> "Tu te relèves de $r° entre l'adresse et l'impact : garde ta posture penchée jusqu'à la balle"
            else -> "Tu te penches de $r° de plus à l'impact qu'à l'adresse"
        }
        return Metric("Angle du dos", "${atAddress.roundToInt()}° → ${atImpact.roundToInt()}°", g, detail)
    }

    /** dx > 0 : le bassin avance vers la balle, en cm. */
    private fun hips(dx: Double): Metric {
        val r = dx.roundToInt()
        val g = grade(dx, 5.0, 10.0)
        val detail = if (g == Grade.OK) {
            "Ton bassin garde sa distance à la balle jusqu'à l'impact : tu restes dans ta posture"
        } else {
            "Ton bassin avance de $r cm vers la balle à la descente (extension précoce) : ça te relève et t'oblige à rattraper le coup avec les mains"
        }
        return Metric("Bassin vers la balle", if (r < 0) "≈ ${-r} cm en arrière" else "≈ $r cm", g, detail)
    }

    private fun leadArm(top: Body, side: String): Metric? {
        if (!top.visible(L_SHOULDER, L_ELBOW, L_WRIST)) return null
        val a = angle(top.pt(L_SHOULDER), top.pt(L_ELBOW), top.pt(L_WRIST))
        val g = when {
            a >= 160 -> Grade.OK
            a >= 145 -> Grade.WARN
            else -> Grade.BAD
        }
        val detail = when (g) {
            Grade.OK -> "Bras bien tendu au sommet : ton arc est large"
            Grade.WARN -> "Bras un peu plié au sommet : cherche plus de largeur à la montée"
            else -> "Bras très plié au sommet : ton arc rétrécit et tu perds de la vitesse"
        }
        return Metric("Bras $side au sommet", "${a.roundToInt()}°", g, detail)
    }

    private fun trailKnee(address: Body, top: Body, side: String): Metric? {
        if (!address.visible(R_HIP, R_KNEE, R_ANKLE) || !top.visible(R_HIP, R_KNEE, R_ANKLE)) return null
        val a0 = angle(address.pt(R_HIP), address.pt(R_KNEE), address.pt(R_ANKLE))
        val a1 = angle(top.pt(R_HIP), top.pt(R_KNEE), top.pt(R_ANKLE))
        val straightening = a1 - a0
        val g = when {
            straightening > 18 -> Grade.BAD
            straightening > 10 -> Grade.WARN
            else -> Grade.OK
        }
        val detail = if (g == Grade.OK) {
            "Ton genou $side garde sa flexion à la montée"
        } else {
            "Ton genou $side se tend de ${straightening.roundToInt()}° à la montée : garde-le fléchi pour tourner contre une jambe stable"
        }
        return Metric("Genou $side", "${a0.roundToInt()}° → ${a1.roundToInt()}°", g, detail)
    }

    /** above > 0 : mains au-dessus de l'épaule arrière, en cm. */
    private fun handsAtTop(above: Double, side: String): Metric {
        val r = abs(above).roundToInt()
        val where = if (above >= 0) "au-dessus de l'épaule" else "sous l'épaule"
        return Metric(
            "Mains au sommet",
            "≈ $r cm $where",
            Grade.INFO,
            "Hauteur de tes mains au sommet par rapport à ton épaule $side : elle donne l'ampleur de ta montée",
        )
    }

    // ---------- Outils ----------

    private fun body(f: PoseFrame, meta: ClipMeta): Body {
        val w = meta.displayW.toDouble()
        val h = meta.displayH.toDouble()
        val x = DoubleArray(33)
        val y = DoubleArray(33)
        val v = DoubleArray(33)
        for (k in 0 until 33) {
            // De 11 à 32, les points vont par paires gauche (impair) / droite (pair) : on les échange pour un gaucher.
            val src = if (!meta.leftHanded || k < 11) k else if (k % 2 == 1) k + 1 else k - 1
            val px = f.x(src) * w
            x[k] = if (meta.leftHanded) w - px else px
            y[k] = f.y(src) * h
            v[k] = f.vis(src).toDouble()
        }
        return Body(x, y, v)
    }

    /** Moyenne des points de l'échantillon le plus proche de l'image i et de ses deux voisins, pour lisser le bruit. */
    private fun bodyAt(frames: List<PoseFrame>, bodies: List<Body>, i: Int): Body {
        val c = frames.indices.minBy { abs(frames[it].i - i) }
        val group = bodies.subList(max(c - 1, 0), min(c + 2, bodies.size))
        fun avg(sel: (Body) -> DoubleArray) = DoubleArray(33) { k -> group.sumOf { sel(it)[k] } / group.size }
        return Body(avg { it.x }, avg { it.y }, avg { it.v })
    }

    private fun time(meta: ClipMeta, i: Int) = meta.ptsUs[i.coerceIn(0, meta.frameCount - 1)] / 1e6

    /** Moyenne glissante sur 5 échantillons. */
    private fun smooth(a: DoubleArray) = DoubleArray(a.size) { j ->
        val lo = max(0, j - 2)
        val hi = min(a.size - 1, j + 2)
        (lo..hi).sumOf { a[it] } / (hi - lo + 1)
    }

    /** Inclinaison du tronc vers la balle (hanches → épaules) par rapport à la verticale, en degrés. */
    private fun spineAngle(b: Body): Double {
        val s = b.mid(L_SHOULDER, R_SHOULDER)
        val p = b.mid(L_HIP, R_HIP)
        return Math.toDegrees(atan2(s.x - p.x, p.y - s.y))
    }

    /** Angle au sommet b du triangle a-b-c, en degrés. */
    private fun angle(a: Pt, b: Pt, c: Pt): Double {
        val ux = a.x - b.x
        val uy = a.y - b.y
        val vx = c.x - b.x
        val vy = c.y - b.y
        val norm = hypot(ux, uy) * hypot(vx, vy)
        if (norm == 0.0) return 180.0
        return Math.toDegrees(acos(((ux * vx + uy * vy) / norm).coerceIn(-1.0, 1.0)))
    }

    private fun dist(a: Pt, b: Pt) = hypot(a.x - b.x, a.y - b.y)

    private fun grade(v: Double, ok: Double, warn: Double) = when {
        v < ok -> Grade.OK
        v < warn -> Grade.WARN
        else -> Grade.BAD
    }

    private fun f1(v: Double) = String.format(Locale.FRANCE, "%.1f", v)
    private fun f2(v: Double) = String.format(Locale.FRANCE, "%.2f", v)
}
