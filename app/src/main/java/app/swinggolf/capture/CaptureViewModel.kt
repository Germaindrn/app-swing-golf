package app.swinggolf.capture

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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

data class CaptureUiState(
    val config: HsConfig?,
    val mode: CaptureMode,
    val audioAllowed: Boolean,
    val ev: Int,
    val club: Club,
    val sensitivity: Int,
    /** Seuil du détecteur (0–1), à placer sur l'indicateur de niveau sonore. */
    val threshold: Float,
    val running: Boolean = false,
    val status: CaptureStatus = CaptureStatus.STARTING,
    val savedCount: Int = 0,
    val lastClipId: String? = null,
    val error: String? = null,
)

class CaptureViewModel(app: Application) : AndroidViewModel(app) {
    private val settings = Settings(app)
    private val store = ClipStore.get(app)
    private val recorder = HighSpeedRecorder(app)
    private val detector = ImpactDetector(app, ::onImpact).apply { sensitivity = settings.sensitivity }

    private val config = recorder.chooseConfig(settings.fullHd, settings.fps)
    private val audioGranted =
        ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private val _state = MutableStateFlow(
        CaptureUiState(
            config = config,
            mode = if (audioGranted) CaptureMode.AUTO else CaptureMode.MANUAL,
            audioAllowed = audioGranted,
            ev = config?.let { settings.ev.coerceIn(it.evRange.lower, it.evRange.upper) } ?: 0,
            club = settings.club,
            sensitivity = settings.sensitivity,
            threshold = detector.threshold,
            error = if (config == null) "Ce téléphone ne propose pas de ralenti aux applications" else null,
        ),
    )
    val state: StateFlow<CaptureUiState> = _state.asStateFlow()

    /** Temps de pose, ISO et durée en mémoire, mis à jour à chaque image. */
    val live: StateFlow<LiveInfo> = recorder.live

    /** Niveau sonore crête (0–1). */
    val soundLevel: StateFlow<Float> = detector.level

    // Démarrage et arrêt passent par ce verrou : les rappels de la surface et du cycle de vie peuvent se croiser.
    private val lifecycleMutex = Mutex()
    private var activeSurface: Surface? = null
    private val saving = AtomicBoolean(false)
    private var statusJob: Job? = null

    // Orientation de l'appareil (0, 90, 180, 270) et dernier vecteur gravité, lus au moment de sauvegarder.
    @Volatile private var deviceOrientation = 0
    @Volatile private var gravity: FloatArray? = null

    private val orientationListener = object : OrientationEventListener(app) {
        override fun onOrientationChanged(orientation: Int) {
            if (orientation != ORIENTATION_UNKNOWN) deviceOrientation = (orientation + 45) / 90 % 4 * 90
        }
    }

    private val sensorManager = app.getSystemService(SensorManager::class.java)
    private val gravityListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            gravity = event.values.copyOf(3)
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    }

    fun onSurfaceReady(surface: Surface) {
        val cfg = config ?: return
        viewModelScope.launch {
            lifecycleMutex.withLock {
                if (activeSurface === surface) return@withLock
                try {
                    recorder.start(surface, cfg, _state.value.ev)
                } catch (e: Exception) {
                    // Une annulation se propage ; un délai dépassé ou une erreur caméra s'affiche.
                    currentCoroutineContext().ensureActive()
                    recorder.stop()
                    _state.update { it.copy(running = false, error = "La caméra n'a pas pu démarrer : ${e.message}") }
                    return@withLock
                }
                activeSurface = surface
                startSensors()
                if (wantsDetector()) detector.start()
                _state.update { it.copy(running = true, error = null, status = CaptureStatus.WAITING) }
            }
        }
    }

    fun onSurfaceGone() {
        viewModelScope.launch {
            lifecycleMutex.withLock {
                if (activeSurface == null) return@withLock
                activeSurface = null
                stopSensors()
                withContext(Dispatchers.Default) { detector.stop() }
                recorder.stop()
                _state.update { it.copy(running = false, status = CaptureStatus.STARTING) }
            }
        }
    }

    /** À appeler après la demande de permission du micro. */
    fun onAudioPermission(granted: Boolean) {
        if (granted == _state.value.audioAllowed) return
        _state.update { it.copy(audioAllowed = granted, mode = if (granted) CaptureMode.AUTO else CaptureMode.MANUAL) }
        syncDetector()
    }

    fun setMode(mode: CaptureMode) {
        if (mode == CaptureMode.AUTO && !_state.value.audioAllowed) return
        _state.update { it.copy(mode = mode) }
        syncDetector()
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

    /** Mode manuel : garde les dernières secondes du tampon. */
    fun keepLastSeconds() {
        if (activeSurface == null || !saving.compareAndSet(false, true)) return
        val now = recorder.newestPtsUs()
        if (now == null) {
            saving.set(false)
            return
        }
        statusJob?.cancel()
        _state.update { it.copy(status = CaptureStatus.SAVING) }
        viewModelScope.launch { saveClip(startUs = now - MANUAL_US, endUs = now, triggerUs = null) }
    }

    /** Appelé par le détecteur, sur son propre fil. */
    private fun onImpact(elapsedRealtimeNs: Long, nanoTimeNs: Long) {
        if (!saving.compareAndSet(false, true)) return
        val triggerUs = recorder.clockUs(elapsedRealtimeNs, nanoTimeNs)
        viewModelScope.launch {
            statusJob?.cancel()
            _state.update { it.copy(status = CaptureStatus.DETECTED) }
            delay(AFTER_US / 1000 + 150) // laisse le temps au finish d'être filmé
            saveClip(startUs = triggerUs - BEFORE_US, endUs = triggerUs + AFTER_US, triggerUs = triggerUs)
        }
    }

    private suspend fun saveClip(startUs: Long, endUs: Long, triggerUs: Long?) {
        try {
            val cfg = config ?: return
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

    /** Laisse le résultat affiché quelques secondes puis revient à l'attente. */
    private fun showBriefly() {
        statusJob?.cancel()
        statusJob = viewModelScope.launch {
            delay(2500)
            _state.update { if (it.running) it.copy(status = CaptureStatus.WAITING) else it }
        }
    }

    /** Inclinaison de la caméra au-dessus de l'horizon (positive vers le haut). */
    private fun pitchDeg(): Double {
        val g = gravity ?: return 0.0
        val norm = sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2])
        if (norm < 1e-3f) return 0.0
        return Math.toDegrees(asin((-g[2] / norm).coerceIn(-1f, 1f).toDouble()))
    }

    private fun wantsDetector() = _state.value.mode == CaptureMode.AUTO && _state.value.audioAllowed

    private fun syncDetector() {
        viewModelScope.launch {
            lifecycleMutex.withLock {
                if (activeSurface == null) return@withLock
                if (wantsDetector()) detector.start() else withContext(Dispatchers.Default) { detector.stop() }
            }
        }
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
        const val MANUAL_US = 8_000_000L
    }
}
