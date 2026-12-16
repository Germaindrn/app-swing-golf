package app.swinggolf.capture

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import app.swinggolf.data.Club
import app.swinggolf.data.ClipMeta
import app.swinggolf.data.ClipStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.nio.ByteBuffer
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Réglage de capture retenu pour ce téléphone. */
data class HsConfig(val camId: String, val size: Size, val fps: Int, val evRange: Range<Int>, val evStep: Double, val sensorOrientation: Int)

/** [measuredFps] : cadence réellement reçue de l'encodeur, mesurée sur le tampon. */
data class LiveInfo(val exposureNs: Long = 0, val iso: Int = 0, val bufferedSec: Double = 0.0, val measuredFps: Double = 0.0)

/** Ce que l'appelant fournit au moment de sauvegarder. */
data class SaveInfo(val rotation: Int, val pitchDeg: Double, val club: Club, val leftHanded: Boolean)

/**
 * Filme en continu en ralenti (session « high speed » de Camera2) et garde en mémoire les dernières
 * secondes déjà encodées. Un swing est sauvegardé en découpant ce tampon autour de l'impact.
 */
class HighSpeedRecorder(private val ctx: Context) {
    private val cm = ctx.getSystemService(CameraManager::class.java)
    private val camThread = HandlerThread("hs-camera").apply { start() }
    private val camHandler = Handler(camThread.looper)
    private val camExecutor = Executor { camHandler.post(it) }
    private val encThread = HandlerThread("hs-encoder").apply { start() }
    private val encHandler = Handler(encThread.looper)

    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var encoder: MediaCodec? = null
    private var encoderSurface: Surface? = null
    private var preview: Surface? = null
    private var config: HsConfig? = null
    @Volatile private var outFormat: MediaFormat? = null
    @Volatile private var cropWidth = 0
    @Volatile private var realtimeClock = true
    @Volatile private var lagRealtimeUs = Long.MIN_VALUE
    @Volatile private var lagMonotonicUs = Long.MIN_VALUE

    private class Packet(val ptsUs: Long, val key: Boolean, val data: ByteArray)
    private val packets = ArrayDeque<Packet>()
    /** Mémoire tampon : 8 s de clip + la marge d'une image clé et le temps d'écrire. */
    private val ringUs = 11_000_000L

    @Volatile private var lastLogMs = 0L
    private val _live = MutableStateFlow(LiveInfo())
    val live: StateFlow<LiveInfo> = _live

    /** Cadences ralenti que ce téléphone sait vraiment tenir (120, 240 i/s), sans jamais en inventer. */
    fun availableFps(wantFullHd: Boolean): List<Int> =
        listOf(120, 240).filter { chooseConfig(wantFullHd, it)?.fps == it }

    /** Choisit la caméra arrière et le mode ralenti le plus proche de ce qui est demandé. */
    fun chooseConfig(wantFullHd: Boolean, wantFps: Int): HsConfig? {
        val sizes = if (wantFullHd) listOf(Size(1920, 1080), Size(1280, 720)) else listOf(Size(1280, 720), Size(1920, 1080))
        val fpsList = listOf(wantFps, 240, 120).distinct()
        for (id in cm.cameraIdList) {
            val ch = cm.getCameraCharacteristics(id)
            if (ch.get(CameraCharacteristics.LENS_FACING) != CameraCharacteristics.LENS_FACING_BACK) continue
            val caps = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: continue
            if (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO !in caps) continue
            val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: continue
            val hsSizes = runCatching { map.highSpeedVideoSizes.toList() }.getOrDefault(emptyList())
            for (fps in fpsList) for (s in sizes) {
                if (s !in hsSizes) continue
                val ranges = map.getHighSpeedVideoFpsRangesFor(s)
                if (ranges.none { it.lower == fps && it.upper == fps }) continue
                if (findEncoder(s, fps) == null && s.width > 1280) continue
                val step = ch.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toDouble() ?: (1.0 / 3)
                return HsConfig(id, s, fps, ch.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE) ?: Range(0, 0), step,
                    ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90)
            }
        }
        return null
    }

    private fun findEncoder(s: Size, fps: Int): Pair<String, String>? {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder }
        for (mime in listOf(MediaFormat.MIMETYPE_VIDEO_AVC, MediaFormat.MIMETYPE_VIDEO_HEVC)) {
            val ok = list.filter { info ->
                mime in info.supportedTypes.map { it.lowercase() } &&
                    runCatching { info.getCapabilitiesForType(mime).videoCapabilities?.areSizeAndRateSupported(s.width, s.height, fps.toDouble()) == true }
                        .getOrDefault(false)
            }.sortedByDescending { it.isHardwareAccelerated }
            ok.firstOrNull()?.let { return it.name to mime }
        }
        return null
    }

    suspend fun start(previewSurface: Surface, cfg: HsConfig, ev: Int) {
        stop()
        config = cfg
        preview = previewSurface
        synchronized(packets) { packets.clear() }
        lagRealtimeUs = Long.MIN_VALUE
        lagMonotonicUs = Long.MIN_VALUE
        outFormat = null

        val ch = cm.getCameraCharacteristics(cfg.camId)
        realtimeClock = ch.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE) ==
            CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME

        // Encodeur vidéo alimenté directement par la caméra.
        val (name, mime) = findEncoder(cfg.size, cfg.fps) ?: ("" to MediaFormat.MIMETYPE_VIDEO_AVC)
        val enc = if (name.isNotEmpty()) MediaCodec.createByCodecName(name) else MediaCodec.createEncoderByType(mime)
        val pixelsPerSec = cfg.size.width.toLong() * cfg.size.height * cfg.fps
        val format = MediaFormat.createVideoFormat(mime, cfg.size.width, cfg.size.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, (pixelsPerSec / 8).coerceIn(10_000_000, 80_000_000).toInt())
            setInteger(MediaFormat.KEY_FRAME_RATE, cfg.fps)
            // Images clés fréquentes : on peut couper le clip au plus près et reculer image par image rapidement.
            setFloat(MediaFormat.KEY_I_FRAME_INTERVAL, 0.25f)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
        }
        enc.setCallback(object : MediaCodec.Callback() {
            override fun onInputBufferAvailable(codec: MediaCodec, index: Int) = Unit

            override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                try {
                    val buf: ByteBuffer? = codec.getOutputBuffer(index)
                    if (buf != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val data = ByteArray(info.size)
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        buf.get(data)
                        addPacket(Packet(info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0, data))
                    }
                    codec.releaseOutputBuffer(index, false)
                } catch (e: IllegalStateException) {
                    // encodeur arrêté entre-temps
                }
            }

            override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
                Log.e(TAG, "encodeur", e)
            }

            override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {
                outFormat = format
            }
        }, encHandler)
        enc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val encSurface = enc.createInputSurface()
        enc.start()
        encoder = enc
        encoderSurface = encSurface

        val cam = withTimeout(5000) { open(cfg.camId) }
        camera = cam
        val s = withTimeout(5000) { createSession(cam, listOf(previewSurface, encSurface)) }
        session = s
        applyRequest(ev)
    }

    fun setEv(ev: Int) = runCatching { applyRequest(ev) }

    private fun applyRequest(ev: Int) {
        val cam = camera ?: return
        val s = session as? CameraConstrainedHighSpeedCaptureSession ?: return
        val cfg = config ?: return
        val req = cam.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
            preview?.let { addTarget(it) }
            encoderSurface?.let { addTarget(it) }
            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
            set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(cfg.fps, cfg.fps))
            set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, ev.coerceIn(cfg.evRange.lower, cfg.evRange.upper))
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        }.build()
        s.setRepeatingBurst(s.createHighSpeedRequestList(req), object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                result.get(CaptureResult.SCALER_CROP_REGION)?.let { cropWidth = it.width() }
                val exp = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: return
                val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: 0
                val (buffered, count) = synchronized(packets) {
                    (if (packets.size < 2) 0.0 else (packets.last().ptsUs - packets.first().ptsUs) / 1e6) to packets.size
                }
                val fps = if (buffered > 0.5) (count - 1) / buffered else 0.0
                _live.value = LiveInfo(exp, iso, buffered, fps)
                val now = SystemClock.elapsedRealtime()
                if (now - lastLogMs > 5000 && fps > 0) {
                    lastLogMs = now
                    Log.i(TAG, "cadence mesurée %.1f i/s (demandée ${cfg.fps}), tampon %.1f s".format(java.util.Locale.ROOT, fps, buffered))
                }
            }
        }, camHandler)
    }

    private fun addPacket(p: Packet) = synchronized(packets) {
        // Écart entre l'arrivée de l'image et son horodatage, dans les deux horloges du système.
        // Constaté sur Honor 200 Pro : la caméra se dit « REALTIME » mais l'encodeur horodate en monotone.
        lagRealtimeUs = SystemClock.elapsedRealtimeNanos() / 1000 - p.ptsUs
        lagMonotonicUs = System.nanoTime() / 1000 - p.ptsUs
        packets.addLast(p)
        // On retire les plus anciens par groupes commençant à une image clé, en gardant au moins ringUs.
        while (true) {
            val nextKey = packets.indexOfFirst { it !== packets.first() && it.key }
            if (nextKey <= 0) break
            if (p.ptsUs - packets[nextKey].ptsUs < ringUs) break
            repeat(nextKey) { packets.removeFirst() }
        }
    }

    /** Heure actuelle dans l'horloge des images (µs), à partir de l'heure système donnée. */
    fun clockUs(elapsedRealtimeNs: Long, monotonicNs: Long): Long {
        val rt = lagRealtimeUs
        val mono = lagMonotonicUs
        return when {
            // Horloge des images = une des horloges du système : on la prend telle quelle.
            rt in 0..MAX_LAG_US && (realtimeClock || mono !in 0..MAX_LAG_US) -> elapsedRealtimeNs / 1000
            mono in 0..MAX_LAG_US -> monotonicNs / 1000
            // Aucune ne correspond : décalage mesuré sur la dernière image reçue (inclut le retard de l'encodeur).
            rt != Long.MIN_VALUE -> elapsedRealtimeNs / 1000 - rt
            else -> (if (realtimeClock) elapsedRealtimeNs else monotonicNs) / 1000
        }
    }

    fun newestPtsUs(): Long? = synchronized(packets) { packets.lastOrNull()?.ptsUs }

    /**
     * Écrit le clip [startUs, endUs] (horloge des images) dans un MP4.
     * triggerUs : instant de l'impact entendu, ou null pour un enregistrement manuel.
     */
    suspend fun save(store: ClipStore, startUs: Long, endUs: Long, triggerUs: Long?, info: SaveInfo): ClipMeta? =
        withContext(Dispatchers.IO) {
            val cfg = config ?: return@withContext null
            val fmt = outFormat ?: return@withContext null
            val all = synchronized(packets) { packets.toList() }
            if (all.isEmpty()) return@withContext null
            Log.i(TAG, "save [$startUs, $endUs] tampon [${all.first().ptsUs}, ${all.last().ptsUs}] ${all.size} images, retard rt=$lagRealtimeUs mono=$lagMonotonicUs")
            var first = all.indexOfLast { it.key && it.ptsUs <= startUs }
            if (first < 0) first = all.indexOfFirst { it.key }.takeIf { it >= 0 } ?: return@withContext null
            val clip = all.subList(first, all.size).filter { it.ptsUs <= endUs }
            if (clip.size < 10) return@withContext null
            val base = clip.minOf { it.ptsUs }

            val id = store.newId()
            val tmp = java.io.File(store.dir, "$id.tmp")
            val muxer = MediaMuxer(tmp.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                muxer.setOrientationHint(info.rotation)
                val track = muxer.addTrack(fmt)
                muxer.start()
                val bi = MediaCodec.BufferInfo()
                for (p in clip) {
                    bi.set(0, p.data.size, p.ptsUs - base, if (p.key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    muxer.writeSampleData(track, ByteBuffer.wrap(p.data), bi)
                }
                muxer.stop()
            } finally {
                runCatching { muxer.release() }
            }
            if (!tmp.renameTo(store.video(id))) return@withContext null

            val pts = clip.map { it.ptsUs - base }.sorted().toLongArray()
            val trigIdx = triggerUs?.let { t -> pts.indexOfFirst { it >= t - base }.takeIf { it >= 0 } } ?: -1
            val meta = ClipMeta(
                id = id,
                createdMs = System.currentTimeMillis(),
                width = cfg.size.width,
                height = cfg.size.height,
                rotation = info.rotation,
                fps = cfg.fps,
                ptsUs = pts,
                triggerIndex = trigIdx,
                club = info.club,
                leftHanded = info.leftHanded,
                focalPx = focalPx(cfg),
                pitchDeg = info.pitchDeg,
                exposureNs = _live.value.exposureNs,
                iso = _live.value.iso,
            )
            store.saveMeta(meta)
            meta
        }

    /** Focale en pixels de la vidéo : focale (mm) / largeur du capteur (mm) × largeur de l'image, corrigée du recadrage. */
    private fun focalPx(cfg: HsConfig): Double {
        val ch = cm.getCameraCharacteristics(cfg.camId)
        val active = ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        val physical = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val pixelArray = ch.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
        val focal = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
        val activeW = active?.width() ?: return cfg.size.width * 0.75
        val fActive = ch.get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION)?.getOrNull(0)?.toDouble()?.takeIf { it > 0 }
            ?: if (focal != null && physical != null && pixelArray != null) focal / (physical.width / pixelArray.width) .toDouble() else null
            ?: return cfg.size.width * 0.75
        val crop = cropWidth.takeIf { it > 0 } ?: activeW
        return fActive * cfg.size.width / crop
    }

    suspend fun stop() = withContext(Dispatchers.Default) {
        runCatching { session?.stopRepeating() }
        runCatching { session?.close() }
        runCatching { camera?.close() }
        runCatching { encoder?.stop() }
        runCatching { encoder?.release() }
        runCatching { encoderSurface?.release() }
        session = null
        camera = null
        encoder = null
        encoderSurface = null
    }

    fun release() {
        camThread.quitSafely()
        encThread.quitSafely()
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
        }, camHandler)
    }

    private suspend fun createSession(cam: CameraDevice, surfaces: List<Surface>): CameraCaptureSession =
        suspendCancellableCoroutine { cont ->
            val cb = object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    if (cont.isActive) cont.resume(s) else s.close()
                }

                override fun onConfigureFailed(s: CameraCaptureSession) {
                    if (cont.isActive) cont.resumeWithException(IllegalStateException("mode ralenti refusé par la caméra"))
                }
            }
            cam.createCaptureSession(
                SessionConfiguration(SessionConfiguration.SESSION_HIGH_SPEED, surfaces.map { OutputConfiguration(it) }, camExecutor, cb),
            )
        }

    companion object {
        private const val TAG = "HighSpeedRecorder"
        /** Retard maximal plausible entre la prise d'une image et son arrivée en sortie d'encodeur. */
        private const val MAX_LAG_US = 1_000_000L
    }
}
