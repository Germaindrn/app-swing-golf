package app.swinggolf.capture

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Écoute le micro et signale un impact de balle : un bruit très bref, nettement plus fort que le bruit
 * de fond. Appelle onImpact(elapsedRealtimeNs, nanoTime) avec l'heure estimée du bruit.
 */
class ImpactDetector(private val ctx: Context, private val onImpact: (Long, Long) -> Unit) {
    private val _level = MutableStateFlow(0f)
    /** Niveau sonore crête (0–1), pour l'indicateur à l'écran. */
    val level: StateFlow<Float> = _level

    /** 1 (peu sensible) à 10 (très sensible). */
    @Volatile var sensitivity = 5
    @Volatile var enabled = true
    @Volatile private var running = false
    private var thread: Thread? = null

    /** Seuil absolu actuel (0–1), affiché sur l'indicateur. */
    val threshold get() = (0.85f - sensitivity * 0.075f).coerceAtLeast(0.08f)

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        val rate = 48_000
        val chunk = 480 // 10 ms
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val am = ctx.getSystemService(AudioManager::class.java)
        // Source sans traitement si possible : le contrôle automatique de gain écraserait les pics.
        val source = if (am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true")
            MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION
        val rec = try {
            AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(minBuf, chunk * 8))
        } catch (e: Exception) {
            return
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return
        }
        running = true
        thread = Thread({
            val buf = ShortArray(chunk)
            var background = 0.01f
            // Pas de déclenchement pendant la mise en route du micro (clic de démarrage, bruit de fond pas encore estimé).
            var lastTrigger = SystemClock.elapsedRealtime() - 3000 + WARMUP_MS
            var shown = 0f
            rec.startRecording()
            while (running) {
                val n = rec.read(buf, 0, chunk)
                if (n <= 0) continue
                var peak = 0
                var sum = 0.0
                for (i in 0 until n) {
                    val v = abs(buf[i].toInt())
                    if (v > peak) peak = v
                    sum += v.toDouble() * v
                }
                val p = peak / 32768f
                val rms = (sqrt(sum / n) / 32768).toFloat()
                shown = max(p, shown * 0.85f)
                _level.value = shown

                val now = SystemClock.elapsedRealtime()
                val ratio = 22f - sensitivity * 1.6f
                if (enabled && p > threshold && p > background * ratio && now - lastTrigger > 3000) {
                    lastTrigger = now
                    // Le bruit a eu lieu dans le bloc qu'on vient de lire (~10 ms) plus la latence du micro.
                    val latencyNs = 25_000_000L
                    onImpact(SystemClock.elapsedRealtimeNanos() - latencyNs, System.nanoTime() - latencyNs)
                }
                background = (background * 0.98f + rms * 0.02f).coerceAtLeast(0.002f)
            }
            rec.stop()
            rec.release()
        }, "impact-detector").apply { start() }
    }

    private companion object {
        const val WARMUP_MS = 600L
    }

    fun stop() {
        running = false
        thread?.join(500)
        thread = null
        _level.value = 0f
    }
}
