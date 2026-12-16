package app.swinggolf.analysis

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import app.swinggolf.data.Analysis
import app.swinggolf.data.BallPoint
import app.swinggolf.data.ClipMeta
import app.swinggolf.data.ClipStore
import app.swinggolf.data.PoseFrame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.max

/** File d'attente des analyses : une à la fois, en arrière-plan. */
object AnalysisQueue {
    data class Progress(val step: String, val fraction: Float)

    private val _progress = MutableStateFlow<Map<String, Progress>>(emptyMap())
    val progress: StateFlow<Map<String, Progress>> = _progress

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val queue = Channel<Pair<Context, String>>(Channel.UNLIMITED)

    init {
        scope.launch {
            for ((ctx, id) in queue) {
                val store = ClipStore.get(ctx)
                val meta = store.get(id) ?: continue
                val result = try {
                    ClipAnalyzer(ctx).analyse(meta) { step, f ->
                        _progress.update { it + (id to Progress(step, f)) }
                    }
                } catch (e: Exception) {
                    Log.e("Analyse", "clip $id", e)
                    Analysis(status = "error", message = e.message ?: e.javaClass.simpleName)
                }
                if (store.video(id).exists()) store.saveAnalysis(id, result)
                _progress.update { it - id }
            }
        }
    }

    fun enqueue(ctx: Context, id: String) {
        _progress.update { it + (id to Progress("En attente…", 0f)) }
        queue.trySend(ctx.applicationContext to id)
    }
}

/**
 * Analyse d'un clip en deux passes sur la vidéo :
 * 1. toutes les images : points du corps (une image sur deux) et présence de chaque balle possible ;
 * 2. après l'impact : suivi de la balle en vol.
 */
class ClipAnalyzer(private val ctx: Context) {
    private val store = ClipStore.get(ctx)

    fun analyse(meta: ClipMeta, progress: (String, Float) -> Unit): Analysis {
        val path = store.video(meta.id).absolutePath
        val n = meta.frameCount
        val trig = meta.triggerIndex
        // Corps : une image sur deux autour du swing (2,5 s avant l'impact, 1,5 s après), plus espacé ailleurs.
        val swingFrom = if (trig >= 0) trig - (meta.fps * 2.5).toInt() else 0
        val swingTo = if (trig >= 0) trig + (meta.fps * 1.5).toInt() else n
        fun poseHere(i: Int) = if (trig < 0) i % 3 == 0 else if (i in swingFrom..swingTo) i % 2 == 0 else i % 6 == 0
        // Balle : recherche une fois par seconde (elle n'est peut-être pas encore posée au début du clip).
        fun searchHere(i: Int) = i % meta.fps == 0
        val thumbAt = (if (trig >= 0) trig - meta.fps / 2 else n / 2).coerceIn(0, n - 1)
        var thumbSaved = false

        val candidates = mutableListOf<Candidate>()
        val contrasts = mutableListOf<FloatArray>()
        val pose = mutableListOf<PoseFrame>()

        // --- Passe 1 ---
        PoseRunner(ctx).use { runner ->
            FrameDecoder.decode(path, meta, 0, n - 1, color = { searchHere(it) || poseHere(it) }) { i, f ->
                if (searchHere(i) && candidates.size < 20) {
                    val hint = meta.ballHint?.let { it.first * f.w to it.second * f.h }
                    for (c in BallTracker.findCandidates(f, hint)) {
                        if (candidates.any { hypot(it.x - c.x, it.y - c.y) < max(it.d, 8.0) }) continue
                        candidates += c
                        contrasts += FloatArray(n) { Float.NaN }
                    }
                }
                for ((k, c) in candidates.withIndex()) contrasts[k][i] = BallTracker.contrast(f, c.x, c.y, c.d).toFloat()
                if (poseHere(i)) {
                    val bmp = f.toBitmap(384)
                    runner.detect(bmp, meta.ptsUs[i] / 1000)?.let { pose += PoseFrame(i, it) }
                    if (!thumbSaved && i >= thumbAt) {
                        saveThumb(meta.id, bmp)
                        thumbSaved = true
                    }
                    bmp.recycle()
                }
                if (i % 24 == 0) progress("Corps et balle…", 0.8f * i / n)
                true
            }
        }

        // --- Impact et balle frappée ---
        val hit = BallTracker.findImpact(contrasts, n, meta.triggerIndex, meta.fps)
        var impact = hit?.second
        val rest = hit?.let { candidates[it.first] }
        var seen: List<Seen> = emptyList()

        // --- Passe 2 : suivi en vol ---
        if (rest != null && impact != null) {
            progress("Suivi de la balle…", 0.85f)
            val follower = BallTracker.Follower(rest, impact, meta.displayW, meta.displayH)
            val last = (impact + (meta.fps * 0.7).toInt()).coerceAtMost(n - 1)
            FrameDecoder.decode(path, meta, (impact - 1).coerceAtLeast(0), last, color = { false }) { i, f ->
                follower.feed(i, f)
                !follower.done
            }
            seen = follower.seen
        }

        // --- Vol ---
        progress("Calcul du vol…", 0.92f)
        val flight = if (rest != null && impact != null) FlightModel.estimate(rest, seen, meta, impact) else null

        // --- Corps ---
        val body = PoseMetrics.compute(pose, meta, impact)
        if (impact == null) impact = body.phases["impact"]

        val w = meta.displayW.toDouble()
        val h = meta.displayH.toDouble()
        val status = if (rest == null) "no_ball" else "ok"
        val message = when {
            rest == null -> "Balle non trouvée"
            seen.size < 3 -> "Balle partie, mais pas assez suivie en vol"
            else -> ""
        }
        return Analysis(
            status = status,
            message = message,
            impactIndex = impact,
            ballRest = rest?.let { BallPoint(impact ?: 0, it.x / w, it.y / h, it.d) },
            track = seen.map { BallPoint(it.i, it.x / w, it.y / h, it.d) },
            flight = flight?.flight,
            tracer = flight?.tracer.orEmpty(),
            pose = pose,
            phases = body.phases,
            metrics = body.metrics,
        )
    }

    private fun saveThumb(id: String, bmp: Bitmap) {
        runCatching {
            store.thumb(id).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }
        }
    }
}
