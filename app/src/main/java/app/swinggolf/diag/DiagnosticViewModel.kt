package app.swinggolf.diag

import android.app.Application
import android.hardware.camera2.CameraManager
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

data class DiagState(
    val cameras: List<CamStatic> = emptyList(),
    val staticError: String? = null,
    val running: Boolean = false,
    val progress: String = "",
    val results: List<TestResult> = emptyList(),
)

enum class Level { OK, WARN, BAD }
data class Verdict(val level: Level, val title: String, val detail: String)

class DiagnosticViewModel(app: Application) : AndroidViewModel(app) {
    private val cm = app.getSystemService(CameraManager::class.java)
    private val _state = MutableStateFlow(DiagState())
    val state: StateFlow<DiagState> = _state

    init {
        loadStatic()
    }

    private fun loadStatic() {
        viewModelScope.launch {
            val r = withContext(Dispatchers.Default) { runCatching { readAllCameras(cm) } }
            _state.update {
                it.copy(cameras = r.getOrDefault(emptyList()), staticError = r.exceptionOrNull()?.message)
            }
        }
    }

    /** Lance les essais d'enregistrement sur toutes les caméras arrière qu'on peut ouvrir. */
    fun runLive() {
        if (_state.value.running) return
        viewModelScope.launch {
            _state.update { it.copy(running = true, results = emptyList()) }
            val tester = LiveTester(getApplication())
            try {
                // Les caméras physiques s'ouvrent via leur caméra logique : on ne teste que les autres.
                val targets = _state.value.cameras.filter { it.back && it.physicalOf == null }
                for (c in targets) {
                    val ch = runCatching { cm.getCameraCharacteristics(c.id) }.getOrNull() ?: continue
                    for (spec in planTests(c, ch)) {
                        _state.update { it.copy(progress = "Caméra ${c.id} (${c.lensName}) : ${spec.label}…") }
                        val res = withContext(Dispatchers.Default) { tester.run(spec) }
                        _state.update { it.copy(results = it.results + res) }
                    }
                }
                _state.update { it.copy(progress = "Terminé : ${it.results.size} essai(s).") }
            } finally {
                tester.close()
                _state.update { it.copy(running = false) }
            }
        }
    }

    fun verdicts(s: DiagState = _state.value): List<Verdict> {
        val back = s.cameras.filter { it.back }
        if (back.isEmpty()) return listOf(Verdict(Level.BAD, "Aucune caméra arrière trouvée", ""))
        val out = mutableListOf<Verdict>()
        val ok = s.results.filter { it.ok }

        // Cadence normale
        val normal = ok.filter { !it.spec.highSpeed && it.spec.exposureNs == null }
        val bestNormal = normal.maxOfOrNull { it.fileFps ?: it.sensorFps ?: 0.0 }
        val declaredNormal = back.maxOf { it.maxAeFps }
        val n = bestNormal?.roundToInt() ?: declaredNormal
        val src = if (bestNormal != null) "mesuré" else "annoncé, à vérifier par les essais"
        out += when {
            n >= 55 -> Verdict(Level.OK, "$n images/s en vidéo normale ($src)", "Deux fois plus que Chrome : suffisant pour détecter la balle au départ.")
            else -> Verdict(Level.WARN, "$n images/s en vidéo normale ($src)", "Le ralenti sera indispensable.")
        }

        // Ralenti
        val hs = ok.filter { it.spec.highSpeed && (it.fileFps ?: it.sensorFps ?: 0.0) > 0 }
        val bestHs = hs.maxByOrNull { it.fileFps ?: it.sensorFps ?: 0.0 }
        val declaredHs = back.maxOf { it.maxHighSpeedFps }
        out += when {
            bestHs != null -> Verdict(Level.OK, "Ralenti : ${(bestHs.fileFps ?: bestHs.sensorFps!!).roundToInt()} images/s mesurées",
                "En ${bestHs.spec.size.width}×${bestHs.spec.size.height}. La balle sera visible sur beaucoup d'images.")
            declaredHs > 0 && s.results.any { it.spec.highSpeed } -> Verdict(Level.WARN, "Ralenti annoncé ($declaredHs im/s) mais refusé",
                "Le téléphone le déclare, mais l'essai a échoué : voir le détail des essais.")
            declaredHs > 0 -> Verdict(Level.OK, "Ralenti annoncé : jusqu'à $declaredHs images/s", "À confirmer par les essais en direct.")
            else -> Verdict(Level.WARN, "Pas de ralenti accessible aux applications", "Le fabricant le réserve à son appareil photo. On travaillera à $n images/s.")
        }

        // Temps de pose
        val manual = ok.filter { it.spec.exposureNs != null }
        val applied = manual.firstOrNull { r -> r.exposureNs != null && r.exposureNs <= r.spec.exposureNs!! * 1.2 }
        out += when {
            applied != null -> Verdict(Level.OK, "Pose courte appliquée : ${shutterText(applied.exposureNs)}",
                "À ${(applied.fileFps ?: applied.sensorFps ?: 0.0).roundToInt()} images/s. La balle sera nette.")
            manual.isNotEmpty() -> Verdict(Level.WARN, "Pose courte demandée mais pas appliquée",
                "Obtenu : ${shutterText(manual.first().exposureNs)}.")
            back.any { it.manualSensor } -> Verdict(Level.OK, "Réglage manuel du temps de pose disponible", "À confirmer par les essais en direct.")
            else -> Verdict(Level.WARN, "Pas de réglage manuel du temps de pose", "En plein soleil, l'exposition auto sera assez courte ; sous abri, balle floue probable.")
        }
        hs.mapNotNull { it.exposureNs }.minOrNull()?.let {
            out += Verdict(Level.OK, "Pose en ralenti : ${shutterText(it)}", "Mesurée pendant l'essai (réglage automatique).")
        }
        return out
    }

    fun reportText(): String {
        val s = _state.value
        val sb = StringBuilder()
        sb.appendLine("Diagnostic caméra — Swing Golf")
        sb.appendLine("Téléphone : ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}), Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
        if (Build.VERSION.SDK_INT >= 31) sb.appendLine("Puce : ${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}")
        sb.appendLine()
        sb.appendLine("VERDICT")
        verdicts(s).forEach { sb.appendLine("- [${it.level}] ${it.title} — ${it.detail}") }
        sb.appendLine()
        sb.appendLine("ESSAIS")
        if (s.results.isEmpty()) sb.appendLine("(pas lancés)")
        s.results.forEach { r ->
            sb.append("- cam ${r.spec.camId} ${r.spec.label} ${r.spec.size.width}×${r.spec.size.height} [${r.spec.fps.lower},${r.spec.fps.upper}] : ")
            if (r.error != null) sb.appendLine("ÉCHEC ${r.error}")
            else sb.appendLine("capteur ${r.sensorFps?.let { "%.1f".format(it) } ?: "?"} im/s, fichier ${r.fileFps?.let { "%.1f".format(it) } ?: "?"} im/s (${r.fileFrames ?: "?"} images), pose ${shutterText(r.exposureNs)}, ISO ${r.iso ?: "?"}")
        }
        sb.appendLine()
        sb.appendLine("CAMÉRAS")
        s.cameras.forEach { c ->
            sb.appendLine("# ${c.id} ${c.facing} ${c.lensName}${if (c.hidden) " (cachée)" else ""}${c.physicalOf?.let { " (physique de $it)" } ?: ""}")
            sb.appendLine("  niveau ${c.level} ; focale ${c.focalMm.joinToString()} mm (éq. ${c.eqMm.joinToString()} mm)")
            sb.appendLine("  capacités : ${c.caps.joinToString()}")
            sb.appendLine("  cadences AE : ${c.aeFps.joinToString { "[${it.lower},${it.upper}]" }}")
            sb.appendLine("  vidéo max : ${c.videoMaxFps.entries.joinToString { "${it.key}@${it.value}" }}")
            sb.appendLine("  ralenti : ${if (c.highSpeed.isEmpty()) "aucun" else c.highSpeed.entries.joinToString { (sz, r) -> "${sz.width}×${sz.height} ${r.joinToString { "[${it.lower},${it.upper}]" }}" }}")
            sb.appendLine("  pose : ${shutterText(c.exposureNs?.upper)} → ${shutterText(c.exposureNs?.lower)} ; ISO ${c.iso?.lower ?: "?"}–${c.iso?.upper ?: "?"}")
            if (c.physicalIds.isNotEmpty()) sb.appendLine("  caméras physiques : ${c.physicalIds.joinToString()}")
        }
        s.staticError?.let { sb.appendLine("Erreur lecture : $it") }
        return sb.toString()
    }
}
