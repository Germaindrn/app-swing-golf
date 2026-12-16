package app.swinggolf.ui.home

import app.swinggolf.analysis.AnalysisQueue
import app.swinggolf.data.Analysis
import app.swinggolf.data.Club
import app.swinggolf.ui.fmt
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Espace insécable : « 3,1 : 1 », « 40 % », « 142 m » ne se coupent jamais en fin de ligne. */
internal const val NBSP = " "

/** Deux prises à moins de 45 minutes d'écart appartiennent à la même séance. */
private const val SESSION_GAP_MS = 45 * 60 * 1000L

/** Ce que l'historique garde d'une analyse (le fichier complet contient aussi les points du corps). */
data class SwingSummary(
    val status: String,
    /** Rapport montée : descente, null si non mesuré. */
    val tempo: Double?,
    /** Carry en mètres, seulement si la balle a vraiment été mesurée. */
    val carryM: Double?,
    /** Vitesse de balle en km/h, seulement si mesurée. */
    val ballKmh: Int?,
) {
    companion object {
        fun of(a: Analysis): SwingSummary {
            val tempo = a.metrics.firstOrNull { it.label == "Tempo" }?.value
                ?.substringBefore(':')?.trim()?.replace(',', '.')?.toDoubleOrNull()
            val f = a.flight?.takeIf { it.measured }
            return SwingSummary(a.status, tempo, f?.carryM, f?.let { (it.ballSpeed * 3.6).roundToInt() })
        }
    }
}

/**
 * Une ligne de l'historique. [summary] null : pas d'analyse enregistrée.
 * [read] faux tant que les analyses n'ont pas été relues (on ne dit pas « Pas encore analysé » à tort).
 */
data class HomeClip(
    val id: String,
    val createdMs: Long,
    val club: Club,
    val summary: SwingSummary?,
    val progress: AnalysisQueue.Progress?,
    val read: Boolean = true,
)

/** Prises proches dans le temps, de la plus récente à la plus ancienne. */
data class Session(val key: String, val clips: List<HomeClip>) {
    val startMs get() = clips.last().createdMs
    val endMs get() = clips.first().createdMs
    val meanTempo: Double? get() = clips.mapNotNull { it.summary?.tempo }.takeIf { it.isNotEmpty() }?.average()
}

/** Regroupe des prises triées de la plus récente à la plus ancienne. */
fun sessionsOf(clips: List<HomeClip>): List<Session> {
    val out = mutableListOf<MutableList<HomeClip>>()
    for (c in clips.sortedByDescending { it.createdMs }) {
        val cur = out.lastOrNull()
        if (cur != null && cur.last().createdMs - c.createdMs < SESSION_GAP_MS) cur += c else out += mutableListOf(c)
    }
    // La clé suit la première prise de la séance, qui ne change pas quand on en ajoute.
    return out.map { Session(it.last().id, it) }
}

// ---------------------------------------------------------------- Textes

private val zone: ZoneId get() = ZoneId.systemDefault()
private val dayMonth = DateTimeFormatter.ofPattern("d MMMM", Locale.FRANCE)
private val dayMonthYear = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRANCE)
private val shortDay = DateTimeFormatter.ofPattern("d MMM", Locale.FRANCE)
private val hourMin = DateTimeFormatter.ofPattern("HH:mm", Locale.FRANCE)

private fun date(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

/** « Aujourd'hui », « Hier », « 14 mars », ou « 14 mars 2025 » pour une autre année. */
fun dayLabel(ms: Long, today: LocalDate = LocalDate.now(zone)): String {
    val d = date(ms)
    return when {
        d == today -> "Aujourd'hui"
        d == today.minusDays(1) -> "Hier"
        d.year == today.year -> dayMonth.format(d)
        else -> dayMonthYear.format(d)
    }
}

/** Jour court pour l'axe du graphique : « 14 mars », « 2 déc. ». */
fun shortDayLabel(ms: Long): String = shortDay.format(date(ms))

fun timeLabel(ms: Long): String = hourMin.format(Instant.ofEpochMilli(ms).atZone(zone))

/** « 18:42–19:20 · 7 swings », ou « 1 swing » quand la plage horaire n'apporte rien. */
fun sessionDetail(s: Session): String {
    val n = s.clips.size
    val count = if (n == 1) "1 swing" else "$n swings"
    val from = timeLabel(s.startMs)
    val to = timeLabel(s.endMs)
    return if (n == 1 || from == to) count else "$from–$to · $count"
}

fun tempoText(t: Double) = "${fmt(t)}$NBSP:${NBSP}1"

/** Deuxième ligne d'une prise : analyse en cours, mesures, ou ce qui a manqué. Vide tant qu'on lit les analyses. */
fun swingDetail(c: HomeClip): String {
    if (!c.read && c.progress == null) return ""
    c.progress?.let { p ->
        return if (p.fraction <= 0f) "Analyse en attente" else "Analyse… ${(p.fraction * 100).roundToInt()}$NBSP%"
    }
    val s = c.summary ?: return "Pas encore analysé"
    if (s.status == "error") return "Analyse impossible"
    val parts = buildList {
        s.tempo?.let { add("tempo ${tempoText(it)}") }
        s.carryM?.let { add("carry ${it.roundToInt()}${NBSP}m") }
        if (s.status == "no_ball") add("balle non suivie")
    }
    return parts.joinToString(" · ").ifEmpty { "Aucune mesure" }
}
