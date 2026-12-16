package app.swinggolf.data

import org.json.JSONArray
import org.json.JSONObject

enum class Grade { OK, WARN, BAD, INFO }

/** Position de la balle : x, y normalisés (0–1) dans l'image droite, diamètre en pixels de l'image droite. */
data class BallPoint(val i: Int, val x: Double, val y: Double, val d: Double)

data class Flight(
    val ballSpeed: Double,
    val launchDeg: Double,
    /** Direction de départ, positif = à droite de la ligne de visée. */
    val dirDeg: Double,
    val carryM: Double,
    val apexM: Double,
    val clubSpeed: Double,
    /** Faux si la mesure était hors des valeurs plausibles et a été remplacée par des valeurs typiques. */
    val measured: Boolean,
)

data class Metric(val label: String, val value: String, val grade: Grade, val detail: String)

/** Points du corps d'une image : 33 × (x, y, visibilité), x et y normalisés dans l'image droite. */
class PoseFrame(val i: Int, val lm: FloatArray) {
    fun x(k: Int) = lm[k * 3]
    fun y(k: Int) = lm[k * 3 + 1]
    fun vis(k: Int) = lm[k * 3 + 2]
}

data class Analysis(
    val status: String,
    val message: String = "",
    val impactIndex: Int? = null,
    val ballRest: BallPoint? = null,
    val track: List<BallPoint> = emptyList(),
    val flight: Flight? = null,
    /** Trajectoire prolongée par le modèle de vol (normalisée), après les points vus. */
    val tracer: List<Pair<Double, Double>> = emptyList(),
    val pose: List<PoseFrame> = emptyList(),
    val phases: Map<String, Int> = emptyMap(),
    val metrics: List<Metric> = emptyList(),
) {
    val ok get() = status == "ok"

    /** Points du corps les plus proches de l'image i. */
    fun poseAt(i: Int): PoseFrame? {
        if (pose.isEmpty()) return null
        var lo = 0
        var hi = pose.size - 1
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (pose[mid].i < i) lo = mid + 1 else hi = mid
        }
        val a = pose[lo]
        val b = pose.getOrNull(lo - 1)
        return if (b != null && i - b.i < a.i - i) b else a
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("status", status); put("message", message)
        impactIndex?.let { put("impact", it) }
        ballRest?.let { put("rest", pt(it)) }
        put("track", JSONArray(track.map(::pt)))
        flight?.let {
            put("flight", JSONObject().apply {
                put("v", it.ballSpeed); put("launch", it.launchDeg); put("dir", it.dirDeg)
                put("carry", it.carryM); put("apex", it.apexM); put("club", it.clubSpeed); put("measured", it.measured)
            })
        }
        put("tracer", JSONArray(tracer.map { JSONArray(listOf(r4(it.first), r4(it.second))) }))
        put("pose", JSONArray(pose.map { f ->
            JSONObject().put("i", f.i).put("lm", JSONArray(f.lm.map { r4(it.toDouble()) }))
        }))
        put("phases", JSONObject(phases as Map<*, *>))
        put("metrics", JSONArray(metrics.map {
            JSONObject().put("label", it.label).put("value", it.value).put("grade", it.grade.name).put("detail", it.detail)
        }))
    }

    companion object {
        private fun r4(v: Double) = Math.round(v * 10000) / 10000.0
        private fun pt(p: BallPoint) = JSONArray(listOf(p.i, r4(p.x), r4(p.y), r4(p.d)))
        private fun pt(a: JSONArray) = BallPoint(a.getInt(0), a.getDouble(1), a.getDouble(2), a.getDouble(3))

        fun fromJson(o: JSONObject) = Analysis(
            status = o.getString("status"),
            message = o.optString("message"),
            impactIndex = if (o.has("impact")) o.getInt("impact") else null,
            ballRest = o.optJSONArray("rest")?.let(::pt),
            track = o.optJSONArray("track")?.let { a -> (0 until a.length()).map { pt(a.getJSONArray(it)) } }.orEmpty(),
            flight = o.optJSONObject("flight")?.let {
                Flight(it.getDouble("v"), it.getDouble("launch"), it.getDouble("dir"), it.getDouble("carry"),
                    it.getDouble("apex"), it.getDouble("club"), it.optBoolean("measured", true))
            },
            tracer = o.optJSONArray("tracer")?.let { a ->
                (0 until a.length()).map { a.getJSONArray(it).let { p -> p.getDouble(0) to p.getDouble(1) } }
            }.orEmpty(),
            pose = o.optJSONArray("pose")?.let { a ->
                (0 until a.length()).map { k ->
                    val f = a.getJSONObject(k)
                    val lm = f.getJSONArray("lm")
                    PoseFrame(f.getInt("i"), FloatArray(lm.length()) { lm.getDouble(it).toFloat() })
                }
            }.orEmpty(),
            phases = o.optJSONObject("phases")?.let { p -> p.keys().asSequence().associateWith { p.getInt(it) } }.orEmpty(),
            metrics = o.optJSONArray("metrics")?.let { a ->
                (0 until a.length()).map { k ->
                    val m = a.getJSONObject(k)
                    Metric(m.getString("label"), m.getString("value"), Grade.valueOf(m.getString("grade")), m.optString("detail"))
                }
            }.orEmpty(),
        )
    }
}
