package app.swinggolf.diag

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Range
import android.util.Size
import android.view.Surface
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Un essai d'enregistrement. */
data class TestSpec(
    val camId: String,
    val label: String,
    val size: Size,
    val fps: Range<Int>,
    val highSpeed: Boolean,
    val exposureNs: Long? = null,
    val iso: Int? = null,
)

data class TestResult(
    val spec: TestSpec,
    val error: String? = null,
    /** Cadence mesurée sur les horodatages du capteur. */
    val sensorFps: Double? = null,
    /** Cadence réelle du fichier vidéo enregistré. */
    val fileFps: Double? = null,
    val fileFrames: Int? = null,
    /** Temps de pose effectif (médiane des images), en ns. */
    val exposureNs: Long? = null,
    val iso: Int? = null,
) {
    val ok get() = error == null
}

/** Essais à faire sur une caméra : cadence normale max, la même en pose courte, puis les ralentis. */
fun planTests(c: CamStatic, ch: CameraCharacteristics): List<TestSpec> {
    val out = mutableListOf<TestSpec>()
    val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return out
    val recSizes = map.getOutputSizes(MediaRecorder::class.java)?.toList().orEmpty()
    val size = listOf(Size(1280, 720), Size(1920, 1080)).firstOrNull { it in recSizes }
        ?: recSizes.filter { it.width <= 1920 }.maxByOrNull { it.width * it.height }
        ?: return out
    val best = c.aeFps.maxWithOrNull(compareBy({ it.upper }, { it.lower }))
    if (best != null) {
        val fixed = Range(best.upper, best.upper)
        val range = if (fixed in c.aeFps) fixed else best
        out += TestSpec(c.id, "Normal ${range.upper} im/s", size, range, highSpeed = false)
        if (c.manualSensor && c.exposureNs != null) {
            val exp = 1_000_000L.coerceIn(c.exposureNs.lower, c.exposureNs.upper) // 1/1000 s
            val iso = c.iso?.let { 1600.coerceIn(it.lower, it.upper) }
            out += TestSpec(c.id, "Normal ${range.upper} im/s, pose ${shutterText(exp)}", size, range, false, exp, iso)
        }
    }
    if (c.highSpeed.isNotEmpty()) {
        val hsSize = listOf(Size(1280, 720), Size(1920, 1080)).firstOrNull { it in c.highSpeed } ?: c.highSpeed.keys.first()
        val ranges = c.highSpeed[hsSize].orEmpty()
        val fixed = ranges.filter { it.lower == it.upper }.sortedByDescending { it.upper }
        val picks = (if (fixed.isNotEmpty()) fixed else ranges.sortedByDescending { it.upper }).distinctBy { it.upper }.take(2)
        picks.forEach { out += TestSpec(c.id, "Ralenti ${it.upper} im/s", hsSize, it, highSpeed = true) }
    }
    return out
}

class LiveTester(private val ctx: Context) {
    private val cm = ctx.getSystemService(CameraManager::class.java)
    private val thread = HandlerThread("camera").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }

    fun close() = thread.quitSafely()

    suspend fun run(spec: TestSpec, seconds: Long = 3): TestResult {
        val file = File(ctx.cacheDir, "essai.mp4").apply { delete() }
        var recorder: MediaRecorder? = null
        var camera: CameraDevice? = null
        var session: CameraCaptureSession? = null
        val stamps = ArrayList<Long>()
        val exposures = ArrayList<Long>()
        val isos = ArrayList<Int>()
        var recording = false
        try {
            recorder = newRecorder(file, spec).apply { prepare() }
            val surface = recorder.surface
            camera = withTimeout(5000) { open(spec.camId) }
            session = withTimeout(5000) { createSession(camera, surface, spec.highSpeed) }

            val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                addTarget(surface)
                set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, spec.fps)
                if (spec.exposureNs != null) {
                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                    set(CaptureRequest.SENSOR_EXPOSURE_TIME, spec.exposureNs)
                    set(CaptureRequest.SENSOR_FRAME_DURATION, 1_000_000_000L / spec.fps.upper)
                    spec.iso?.let { set(CaptureRequest.SENSOR_SENSITIVITY, it) }
                }
            }.build()
            val t0 = System.nanoTime()
            val cb = object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, res: TotalCaptureResult) {
                    if (System.nanoTime() - t0 < 500_000_000L) return // démarrage ignoré
                    synchronized(stamps) {
                        res.get(CaptureResult.SENSOR_TIMESTAMP)?.let { stamps += it }
                        res.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { exposures += it }
                        res.get(CaptureResult.SENSOR_SENSITIVITY)?.let { isos += it }
                    }
                }
            }
            if (session is CameraConstrainedHighSpeedCaptureSession) {
                session.setRepeatingBurst(session.createHighSpeedRequestList(req), cb, handler)
            } else {
                session.setRepeatingRequest(req, cb, handler)
            }
            recorder.start()
            recording = true
            delay(seconds * 1000)
            session.stopRepeating()
            recorder.stop()
            recording = false
        } catch (e: Exception) {
            return TestResult(spec, error = "${e.javaClass.simpleName} : ${e.message ?: "?"}")
        } finally {
            if (recording) runCatching { recorder?.stop() }
            runCatching { session?.close() }
            runCatching { camera?.close() }
            runCatching { recorder?.release() }
        }

        val (sorted, expSorted, isoSorted) = synchronized(stamps) { Triple(stamps.sorted(), exposures.sorted(), isos.sorted()) }
        val sensorFps = if (sorted.size > 2) (sorted.size - 1) * 1e9 / (sorted.last() - sorted.first()) else null
        val (fileFps, frames) = analyseFile(file)
        file.delete()
        return TestResult(
            spec,
            sensorFps = sensorFps,
            fileFps = fileFps,
            fileFrames = frames,
            exposureNs = expSorted.getOrNull(expSorted.size / 2),
            iso = isoSorted.getOrNull(isoSorted.size / 2),
        )
    }

    private fun newRecorder(file: File, spec: TestSpec): MediaRecorder {
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()
        val fps = spec.fps.upper
        r.setVideoSource(MediaRecorder.VideoSource.SURFACE)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setOutputFile(file.absolutePath)
        r.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        r.setVideoSize(spec.size.width, spec.size.height)
        r.setVideoFrameRate(fps)
        r.setCaptureRate(fps.toDouble())
        r.setVideoEncodingBitRate((spec.size.width.toLong() * spec.size.height * fps / 8).coerceIn(4_000_000, 80_000_000).toInt())
        return r
    }

    /** Compte les images du fichier : c'est la cadence qu'on aura vraiment pour l'analyse. */
    private fun analyseFile(file: File): Pair<Double?, Int?> {
        if (!file.exists() || file.length() == 0L) return null to null
        val ex = MediaExtractor()
        return try {
            ex.setDataSource(file.absolutePath)
            val track = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            } ?: return null to null
            ex.selectTrack(track)
            val times = ArrayList<Long>()
            while (ex.sampleTime >= 0) {
                times += ex.sampleTime
                ex.advance()
            }
            times.sort()
            val fps = if (times.size > 2) (times.size - 1) * 1e6 / (times.last() - times.first()) else null
            fps to times.size
        } catch (_: Exception) {
            null to null
        } finally {
            ex.release()
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun open(id: String): CameraDevice = suspendCancellableCoroutine { cont ->
        cm.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(c: CameraDevice) {
                if (cont.isActive) cont.resume(c) else c.close()
            }

            override fun onDisconnected(c: CameraDevice) {
                c.close()
                if (cont.isActive) cont.resumeWithException(IllegalStateException("caméra déconnectée"))
            }

            override fun onError(c: CameraDevice, error: Int) {
                c.close()
                if (cont.isActive) cont.resumeWithException(IllegalStateException("caméra en erreur ($error)"))
            }
        }, handler)
    }

    private suspend fun createSession(cam: CameraDevice, surface: Surface, highSpeed: Boolean): CameraCaptureSession =
        suspendCancellableCoroutine { cont ->
            val cb = object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    if (cont.isActive) cont.resume(s) else s.close()
                }

                override fun onConfigureFailed(s: CameraCaptureSession) {
                    if (cont.isActive) cont.resumeWithException(IllegalStateException("mode refusé par la caméra"))
                }
            }
            val type = if (highSpeed) SessionConfiguration.SESSION_HIGH_SPEED else SessionConfiguration.SESSION_REGULAR
            cam.createCaptureSession(SessionConfiguration(type, listOf(OutputConfiguration(surface)), executor, cb))
        }
}
