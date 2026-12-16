package app.swinggolf.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Clubs : nom affiché, spin typique (tr/min), smash factor (vitesse balle / vitesse club). */
enum class Club(val label: String, val spinRpm: Double, val smash: Double) {
    DRIVER("Driver", 2900.0, 1.47),
    WOOD3("Bois 3", 3700.0, 1.45),
    HYBRID("Hybride", 4400.0, 1.40),
    IRON5("Fer 5", 5300.0, 1.36),
    IRON7("Fer 7", 6900.0, 1.33),
    IRON9("Fer 9", 8500.0, 1.28),
    PW("PW", 9200.0, 1.24),
    SW("SW", 10000.0, 1.15);

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: IRON7
    }
}

class Settings(ctx: Context) {
    private val p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    var leftHanded: Boolean
        get() = p.getBoolean("left", false)
        set(v) = p.edit().putBoolean("left", v).apply()
    var fullHd: Boolean
        get() = p.getBoolean("fullHd", true)
        set(v) = p.edit().putBoolean("fullHd", v).apply()
    var fps: Int
        get() = p.getInt("fps", 240)
        set(v) = p.edit().putInt("fps", v).apply()
    var club: Club
        get() = Club.of(p.getString("club", null))
        set(v) = p.edit().putString("club", v.name).apply()
    var ev: Int
        get() = p.getInt("ev", 0)
        set(v) = p.edit().putInt("ev", v).apply()
    /** Sensibilité du déclenchement par le son, de 1 (peu sensible) à 10. */
    var sensitivity: Int
        get() = p.getInt("sens", 5)
        set(v) = p.edit().putInt("sens", v).apply()
    /** Repères d'alignement affichés sur l'aperçu de la caméra. */
    var grid: Boolean
        get() = p.getBoolean("grid", true)
        set(v) = p.edit().putBoolean("grid", v).apply()
    /** Déclenchement : "AUTO" (au son de l'impact) ou "MANUAL". */
    var captureMode: String
        get() = p.getString("captureMode", "AUTO") ?: "AUTO"
        set(v) = p.edit().putString("captureMode", v).apply()
    /** Vrai une fois la phrase d'aide de l'écran Enregistrer vue (elle ne s'affiche qu'une fois). */
    var captureHintSeen: Boolean
        get() = p.getBoolean("captureHint", false)
        set(v) = p.edit().putBoolean("captureHint", v).apply()
}

/** Ce qu'on sait d'un clip au moment de l'enregistrement (fichier <id>.json). */
data class ClipMeta(
    val id: String,
    val createdMs: Long,
    /** Dimensions des images encodées (orientation du capteur). */
    val width: Int,
    val height: Int,
    /** Rotation à appliquer pour voir l'image droite (0, 90, 180, 270). */
    val rotation: Int,
    val fps: Int,
    /** Horodatage de chaque image, en µs depuis le début du clip. */
    val ptsUs: LongArray,
    /** Image où le son de l'impact a été entendu, ou -1 (enregistrement manuel). */
    val triggerIndex: Int,
    var club: Club,
    val leftHanded: Boolean,
    /** Focale en pixels (identique dans les deux axes). */
    val focalPx: Double,
    /** Inclinaison de la caméra au-dessus de l'horizon, en degrés. */
    val pitchDeg: Double,
    val exposureNs: Long,
    val iso: Int,
    /** Position de la balle donnée à la main (coordonnées normalisées de l'image droite), sinon null. */
    var ballHint: Pair<Double, Double>? = null,
) {
    val displayW get() = if (rotation % 180 == 0) width else height
    val displayH get() = if (rotation % 180 == 0) height else width
    val frameCount get() = ptsUs.size
    val title: String get() = SimpleDateFormat("d MMM HH:mm:ss", Locale.FRANCE).format(Date(createdMs))

    fun indexAtUs(us: Long): Int {
        var lo = 0
        var hi = ptsUs.size - 1
        if (hi < 0) return 0
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (ptsUs[mid] <= us) lo = mid else hi = mid - 1
        }
        return lo
    }

    fun toJson() = JSONObject().apply {
        put("id", id); put("created", createdMs); put("w", width); put("h", height); put("rot", rotation)
        put("fps", fps); put("pts", JSONArray(ptsUs.toList())); put("trigger", triggerIndex)
        put("club", club.name); put("left", leftHanded); put("focalPx", focalPx); put("pitch", pitchDeg)
        put("expNs", exposureNs); put("iso", iso)
        ballHint?.let { put("hint", JSONArray(listOf(it.first, it.second))) }
    }

    companion object {
        fun fromJson(o: JSONObject) = ClipMeta(
            id = o.getString("id"),
            createdMs = o.getLong("created"),
            width = o.getInt("w"),
            height = o.getInt("h"),
            rotation = o.getInt("rot"),
            fps = o.getInt("fps"),
            ptsUs = o.getJSONArray("pts").let { a -> LongArray(a.length()) { a.getLong(it) } },
            triggerIndex = o.optInt("trigger", -1),
            club = Club.of(o.optString("club")),
            leftHanded = o.optBoolean("left"),
            focalPx = o.getDouble("focalPx"),
            pitchDeg = o.optDouble("pitch", 0.0),
            exposureNs = o.optLong("expNs"),
            iso = o.optInt("iso"),
            ballHint = o.optJSONArray("hint")?.let { it.getDouble(0) to it.getDouble(1) },
        )
    }
}

/** Accès aux fichiers des clips : <id>.mp4, <id>.json, <id>.analysis.json, <id>.jpg */
class ClipStore private constructor(ctx: Context) {
    val dir: File = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "clips").apply { mkdirs() }
    private val _clips = MutableStateFlow<List<ClipMeta>>(emptyList())
    val clips: StateFlow<List<ClipMeta>> = _clips

    /** Incrémenté à chaque nouvelle analyse, pour que l'interface relise les résultats. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    init {
        refresh()
    }

    fun video(id: String) = File(dir, "$id.mp4")
    fun metaFile(id: String) = File(dir, "$id.json")
    fun analysisFile(id: String) = File(dir, "$id.analysis.json")
    fun thumb(id: String) = File(dir, "$id.jpg")

    fun newId(): String = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.ROOT).format(Date())

    fun refresh() {
        _clips.value = dir.listFiles { f -> f.name.endsWith(".json") && !f.name.endsWith(".analysis.json") }
            .orEmpty()
            .mapNotNull { f -> runCatching { ClipMeta.fromJson(JSONObject(f.readText())) }.getOrNull() }
            .filter { video(it.id).exists() }
            .sortedByDescending { it.createdMs }
    }

    fun get(id: String): ClipMeta? = _clips.value.firstOrNull { it.id == id }
        ?: runCatching { ClipMeta.fromJson(JSONObject(metaFile(id).readText())) }.getOrNull()

    fun saveMeta(m: ClipMeta) {
        metaFile(m.id).writeText(m.toJson().toString())
        refresh()
    }

    fun analysis(id: String): Analysis? =
        runCatching { Analysis.fromJson(JSONObject(analysisFile(id).readText())) }.getOrNull()

    fun saveAnalysis(id: String, a: Analysis) {
        analysisFile(id).writeText(a.toJson().toString())
        _version.value++
    }

    fun delete(id: String) {
        listOf(video(id), metaFile(id), analysisFile(id), thumb(id), File(dir, "$id.draw.json")).forEach { it.delete() }
        refresh()
    }

    companion object {
        @Volatile private var instance: ClipStore? = null
        fun get(ctx: Context): ClipStore = instance ?: synchronized(this) {
            instance ?: ClipStore(ctx.applicationContext).also { instance = it }
        }
    }
}
