package app.swinggolf.capture

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.OrientationEventListener
import android.view.Surface
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.swinggolf.analysis.AnalysisQueue
import app.swinggolf.data.ClipStore
import app.swinggolf.data.Club
import app.swinggolf.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.asin
import kotlin.math.sqrt

enum class CaptureMode { AUTO, MANUAL }

enum class CaptureStatus {
    /** Caméra pas encore démarrée. */
    STARTING,
    WAITING,
    /** Impact entendu, on attend la fin du swing avant d'écrire le clip. */
    DETECTED,
    SAVING,
    SAVED,
    FAILED,
}

/** Erreurs affichées en clair (DESIGN.md §4.5) : ce qui s'est passé et quoi faire. */
enum class CaptureError { NO_SLOW_MOTION, CAMERA, STORAGE }

data class CaptureUiState(
    val config: HsConfig?,
    /** Cadences que ce téléphone tient vraiment, dans l'ordre croissant. */
    val fpsOptions: List<Int>,
    val mode: CaptureMode,
    val audioAllowed: Boolean,
    val ev: Int,
    val club: Club,
    val sensitivity: Int,
    /** Seuil du détecteur (0–1), à placer sur l'indicateur de niveau sonore. */
    val threshold: Float,
    val grid: Boolean,
    /** Vrai tant que la phrase d'aide n'a pas été vue. */
    val showHint: Boolean,
    val running: Boolean = false,
    /** Mode auto : le micro écoute et chaque impact garde un swing. */
    val armed: Boolean = false,
    /** Mode manuel : enregistrement en cours. */
    val recording: Boolean = false,
    /** Début de l'écoute ou de l'enregistrement (SystemClock.elapsedRealtime), pour le timer. */
    val activeSinceMs: Long = 0L,
    val status: CaptureStatus = CaptureStatus.STARTING,
    val savedCount: Int = 0,
    val lastClipId: String? = null,
    val error: CaptureError? = null,
    /** Détail technique de l'erreur caméra (journal), jamais affiché seul. */
    val errorDetail: String? = null,
) {
    val active get() = armed || recording
}

class CaptureViewModel(app: Application) : AndroidViewModel(app) {
    private val settings = Settings(app)
    private val store = ClipStore.get(app)
    private val recorder = HighSpeedRecorder(app)
    private val detector = ImpactDetector(app, ::onImpact).apply {
        sensitivity = settings.sensitivity
        enabled = false
    }

    private val fpsOptions = recorder.availableFps(settings.fullHd)
    private var config = recorder.chooseConfig(settings.fullHd, settings.fps)
    private val audioGranted =
        ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private val _state = MutableStateFlow(
        CaptureUiState(
            config = config,
            fpsOptions = fpsOptions,
            mode = if (audioGranted && settings.captureMode != CaptureMode.MANUAL.name) CaptureMode.AUTO else CaptureMode.MANUAL,
            audioAllowed = audioGranted,
            ev = config?.let { settings.ev.coerceIn(it.evRange.lower, it.evRange.upper) } ?: 0,
            club = settings.club,
            sensitivity = settings.sensitivity,
            threshold = detector.threshold,
            grid = settings.grid,
            showHint = !settings.captureHintSeen,
            lastClipId = store.clips.value.firstOrNull()?.id,
            error = if (config == null) CaptureError.NO_SLOW_MOTION else null,
        ),
    )
    val state: StateFlow<CaptureUiState> = _state.asStateFlow()

    /** Temps de pose, ISO, cadence mesurée et durée en mémoire, mis à jour à chaque image. */
    val live: StateFlow<LiveInfo> = recorder.live

    /** Niveau sonore crête (0–1). */
    val soundLevel: StateFlow<Float> = detector.level

    private val _deviceRotation = MutableStateFlow(0)
    /** Orientation de l'appareil (0, 90, 180, 270), pour tourner icônes et textes comme un appareil photo. */
    val deviceRotation: StateFlow<Int> = _deviceRotation.asStateFlow()

    // Démarrage et arrêt passent par ce verrou : les rappels de la surface et du cycle de vie peuvent se croiser.
    private val lifecycleMutex = Mutex()
    private var activeSurface: Surface? = null
    private var activeTexture: SurfaceTexture? = null
    private val saving = AtomicBoolean(false)
    private var statusJob: Job? = null
    private var autoStopJob: Job? = null
    /** Le niveau du micro est demandé (réglage de la sensibilité), sans déclencher. */
    private var meterWanted = false
    /** Mode manuel : début du clip (horloge des images, µs), une seconde avant l'appui. */
    private var recordStartUs = 0L

    // Orientation de l'appareil (0, 90, 180, 270) et dernier vecteur gravité, lus au moment de sauvegarder.
    @Volatile private var deviceOrientation = 0
    @Volatile private var gravity: FloatArray? = null

    private val orientationListener = object : OrientationEventListener(app) {
        override fun onOrientationChanged(orientation: Int) {
            if (orientation == ORIENTATION_UNKNOWN) return
            // Hystérésis : on ne change qu'à 30° au-delà de la diagonale, pour ne pas osciller à 45°.
            val diff = ((orientation - deviceOrientation + 540) % 360) - 180
            if (kotlin.math.abs(diff) < 60) return
            deviceOrientation = (orientation + 45) / 90 % 4 * 90
            _deviceRotation.value = deviceOrientation
        }
    }

    private val sensorManager = app.getSystemService(SensorManager::class.java)
    private val gravityListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            gravity = event.values.copyOf(3)
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    }

    fun onSurfaceReady(surface: Surface, texture: SurfaceTexture) {
        viewModelScope.launch {
            lifecycleMutex.withLock {
                if (activeSurface === surface) return@withLock
                activeTexture = texture
                startCamera(surface)
            }
        }
    }

    /** À appeler sous [lifecycleMutex]. */
    private suspend fun startCamera(surface: Surface) {
        val cfg = config ?: return
        // Une session ralenti exige un tampon d'aperçu exactement à la taille de la vidéo.
        activeTexture?.setDefaultBufferSize(cfg.size.width, cfg.size.height)
        try {
            recorder.start(surface, cfg, _state.value.ev)
        } catch (e: Exception) {
            // Une annulation se propage ; un délai dépassé ou une erreur caméra s'affiche.
            currentCoroutineContext().ensureActive()
            recorder.stop()
            _state.update { it.copy(running = false, error = CaptureError.CAMERA, errorDetail = e.message) }
            return
        }
        activeSurface = surface
        startSensors()
        syncDetectorLocked()
        _state.update { it.copy(running = true, error = null, errorDetail = null, status = CaptureStatus.WAITING) }
    }

    fun onSurfaceGone() {
        viewModelScope.launch {
            lifecycleMutex.withLock {
                if (activeSurface == null) return@withLock
                // Un enregistrement manuel en cours est gardé avant de couper la caméra.
                if (_state.value.recording) finishRecording(waitEncoder = false)
                activeSurface = null
                _state.update { it.copy(armed = false, recording = false) }
                stopSensors()
                withContext(Dispatchers.Default) { detector.stop() }
                recorder.stop()
                _state.update { it.copy(running = false, status = CaptureStatus.STARTING) }
            }
        }
    }

    /** Après une erreur caméra : nouvel essai avec la même surface. */
    fun retry() {
        viewModelScope.launch {
            lifecycleMutex.withLock {
                val s = activeSurface ?: return@withLock
                activeSurface = null
                startCamera(s)
            }
        }
    }

    /** À appeler après la demande de permission du micro. */
    fun onAudioPermission(granted: Boolean) {
        if (granted == _state.value.audioAllowed) return
        _state.update {
            it.copy(
                audioAllowed = granted,
                mode = if (granted && settings.captureMode != CaptureMode.MANUAL.name) CaptureMode.AUTO else CaptureMode.MANUAL,
            )
        }
        syncDetector()
    }

    fun setMode(mode: CaptureMode) {
        if (mode == CaptureMode.AUTO && !_state.value.audioAllowed) return
        if (_state.value.active) toggle()
        settings.captureMode = mode.name
        _state.update { it.copy(mode = mode) }
        syncDetector()
    }

    /** Le bouton d'enregistrement : arme/désarme l'écoute (auto) ou démarre/arrête (manuel). */
    fun toggle() {
        val s = _state.value
        if (!s.running) return
        if (s.showHint) dismissHint()
        when {
            s.mode == CaptureMode.AUTO && s.armed -> {
                _state.update { it.copy(armed = false) }
                syncDetector()
            }
            s.mode == CaptureMode.AUTO -> {
                if (!s.audioAllowed) return
                statusJob?.cancel()
                _state.update {
                    it.copy(armed = true, activeSinceMs = SystemClock.elapsedRealtime(), status = CaptureStatus.WAITING)
                }
                syncDetector()
            }
            s.recording -> stopRecording()
            else -> startRecording()
        }
    }

    private fun startRecording() {
        recordStartUs = recorder.clockUs(SystemClock.elapsedRealtimeNanos(), System.nanoTime()) - PRE_ROLL_US
        statusJob?.cancel()
        _state.update {
            it.copy(recording = true, activeSinceMs = SystemClock.elapsedRealtime(), status = CaptureStatus.WAITING)
        }
        // Le tampon garde 11 s : au-delà de 10 s (+ 1 s avant l'appui), le début serait déjà effacé.
        autoStopJob?.cancel()
        autoStopJob = viewModelScope.launch {
            delay(MAX_MANUAL_US / 1000)
            stopRecording()
        }
    }

    private fun stopRecording() {
        if (!_state.value.recording) return
        viewModelScope.launch { finishRecording(waitEncoder = true) }
    }

    private suspend fun finishRecording(waitEncoder: Boolean) {
        if (!_state.value.recording) return
        autoStopJob?.cancel()
        val endUs = recorder.clockUs(SystemClock.elapsedRealtimeNanos(), System.nanoTime())
        _state.update { it.copy(recording = false, status = CaptureStatus.SAVING) }
        // Un enregistrement automatique en cours d'écriture passe d'abord.
        while (!saving.compareAndSet(false, true)) delay(50)
        // L'encodeur rend les images avec un peu de retard : on attend que la dernière soit dans le tampon.
        if (waitEncoder) delay(ENCODER_LAG_MS)
        saveClip(startUs = recordStartUs, endUs = endUs, triggerUs = null)
    }

    fun setEv(ev: Int) {
        val cfg = config ?: return
        val v = ev.coerceIn(cfg.evRange.lower, cfg.evRange.upper)
        if (v == _state.value.ev) return
        settings.ev = v
        recorder.setEv(v)
        _state.update { it.copy(ev = v) }
    }

    fun setClub(club: Club) {
        settings.club = club
        _state.update { it.copy(club = club) }
    }

    fun setSensitivity(value: Int) {
        val v = value.coerceIn(1, 10)
        settings.sensitivity = v
        detector.sensitivity = v
        _state.update { it.copy(sensitivity = v, threshold = detector.threshold) }
    }

    fun setGrid(on: Boolean) {
        settings.grid = on
        _state.update { it.copy(grid = on) }
    }

    fun dismissHint() {
        settings.captureHintSeen = true
        _state.update { it.copy(showHint = false) }
    }

    /** Passe à la cadence suivante parmi celles que le téléphone tient ; redémarre la caméra. */
    fun setFps(fps: Int) {
        val s = _state.value
        if (fps !in s.fpsOptions || fps == config?.fps || s.active) return
        val cfg = recorder.chooseConfig(settings.fullHd, fps)?.takeIf { it.fps == fps } ?: return
        settings.fps = fps
        viewModelScope.launch {
            lifecycleMutex.withLock {
                config = cfg
                _state.update { it.copy(config = cfg) }
                val surface = activeSurface ?: return@withLock
                activeSurface = null
                stopSensors()
                withContext(Dispatchers.Default) { detector.stop() }
                recorder.stop()
                _state.update { it.copy(running = false, status = CaptureStatus.STARTING) }
                startCamera(surface)
            }
        }
    }

    /** Ouverture et fermeture des réglages : le niveau du micro n'est mesuré que pendant ce temps (sans déclencher). */
    fun setMeter(on: Boolean) {
        meterWanted = on
        syncDetector()
    }

    /** Appelé par le détecteur, sur son propre fil. */
    private fun onImpact(elapsedRealtimeNs: Long, nanoTimeNs: Long) {
        if (!_state.value.armed || !saving.compareAndSet(false, true)) return
        val triggerUs = recorder.clockUs(elapsedRealtimeNs, nanoTimeNs)
        viewModelScope.launch {
            statusJob?.cancel()
            _state.update { it.copy(status = CaptureStatus.DETECTED) }
            delay(AFTER_US / 1000 + ENCODER_LAG_MS) // laisse le temps au finish d'être filmé
            _state.update { it.copy(status = CaptureStatus.SAVING) }
            saveClip(startUs = triggerUs - BEFORE_US, endUs = triggerUs + AFTER_US, triggerUs = triggerUs)
        }
    }

    /** À appeler avec [saving] déjà pris. */
    private suspend fun saveClip(startUs: Long, endUs: Long, triggerUs: Long?) {
        try {
            val cfg = config ?: return
            if (store.dir.usableSpace < MIN_FREE_BYTES) {
                _state.update { it.copy(status = CaptureStatus.FAILED, error = CaptureError.STORAGE) }
                return
            }
            val info = SaveInfo(
                rotation = (cfg.sensorOrientation + deviceOrientation) % 360,
                pitchDeg = pitchDeg(),
                club = _state.value.club,
                leftHanded = settings.leftHanded,
            )
            // Une écriture commencée va jusqu'au bout, même si l'écran est quitté entre-temps.
            val meta = withContext(NonCancellable) {
                runCatching { recorder.save(store, startUs, endUs, triggerUs, info) }.getOrNull()
                    ?.also { AnalysisQueue.enqueue(getApplication<Application>(), it.id) }
            }
            _state.update {
                if (meta == null) it.copy(status = CaptureStatus.FAILED)
                else it.copy(status = CaptureStatus.SAVED, savedCount = it.savedCount + 1, lastClipId = meta.id)
            }
            showBriefly()
        } finally {
            saving.set(false)
        }
    }

    /** Ferme le message de stockage plein. */
    fun dismissError() {
        if (_state.value.error == CaptureError.STORAGE) _state.update { it.copy(error = null, status = CaptureStatus.WAITING) }
    }

    /** Laisse le résultat affiché quelques secondes puis revient à l'attente. */
    private fun showBriefly() {
        statusJob?.cancel()
        statusJob = viewModelScope.launch {
            delay(2500)
            _state.update { if (it.running && it.status != CaptureStatus.DETECTED) it.copy(status = CaptureStatus.WAITING) else it }
        }
    }

    /** Inclinaison de la caméra au-dessus de l'horizon (positive vers le haut). */
    private fun pitchDeg(): Double {
        val g = gravity ?: return 0.0
        val norm = sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2])
        if (norm < 1e-3f) return 0.0
        return Math.toDegrees(asin((-g[2] / norm).coerceIn(-1f, 1f).toDouble()))
    }

    private fun syncDetector() {
        viewModelScope.launch { lifecycleMutex.withLock { syncDetectorLocked() } }
    }

    /**
     * Le micro n'écoute que session armée (mode auto) ou réglages ouverts pour voir le niveau.
     * Il ne déclenche que session armée. À appeler sous [lifecycleMutex].
     */
    private suspend fun syncDetectorLocked() {
        val s = _state.value
        val trigger = s.armed && s.mode == CaptureMode.AUTO && s.audioAllowed
        val listen = activeSurface != null && s.audioAllowed && (trigger || meterWanted)
        detector.enabled = trigger
        if (listen) detector.start() else withContext(Dispatchers.Default) { detector.stop() }
    }

    private fun startSensors() {
        orientationListener.enable()
        sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let {
            sensorManager.registerListener(gravityListener, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    private fun stopSensors() {
        orientationListener.disable()
        sensorManager.unregisterListener(gravityListener)
    }

    override fun onCleared() {
        stopSensors()
        // viewModelScope est déjà annulé : on termine l'arrêt dans une portée à part.
        CoroutineScope(Dispatchers.Default).launch {
            lifecycleMutex.withLock {
                detector.stop()
                recorder.stop()
                recorder.release()
            }
        }
    }

    companion object {
        /** Durée gardée avant l'impact : la mise en place et toute la montée. */
        const val BEFORE_US = 5_000_000L
        /** Durée gardée après l'impact : le finish et le vol de la balle. */
        const val AFTER_US = 3_000_000L
        /** Mode manuel : ce qui précède l'appui sur le bouton. */
        const val PRE_ROLL_US = 1_000_000L
        /** Mode manuel : arrêt automatique (le tampon garde 11 s). */
        const val MAX_MANUAL_US = 10_000_000L
        /** Retard de l'encodeur entre la prise de vue et l'arrivée de l'image dans le tampon. */
        private const val ENCODER_LAG_MS = 200L
        /** En dessous, un swing (jusqu'à ~100 Mo) risque de ne pas tenir. */
        private const val MIN_FREE_BYTES = 200L * 1024 * 1024
    }
}
