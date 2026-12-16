package app.swinggolf.ui.home

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import app.swinggolf.analysis.AnalysisQueue
import app.swinggolf.data.Club

/*
 * Vérification visuelle en build debug uniquement : l'historique peut être rempli de séances
 * en mémoire (rien n'est écrit sur le téléphone) ou affiché vide, sans toucher aux vraies prises.
 *   adb shell am start -n app.swinggolf/.MainActivity --es screen home --es demo sessions
 *   adb shell am start -n app.swinggolf/.MainActivity --es screen home --es demo empty
 * Une build release ignore ces extras.
 */

enum class Demo { NONE, SESSIONS, EMPTY }

fun demoMode(ctx: Context): Demo {
    if (ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return Demo.NONE
    var c: Context? = ctx
    while (c is ContextWrapper && c !is Activity) c = c.baseContext
    return when ((c as? Activity)?.intent?.getStringExtra("demo")) {
        "sessions" -> Demo.SESSIONS
        "empty" -> Demo.EMPTY
        else -> Demo.NONE
    }
}

fun isDemoId(id: String) = id.startsWith("demo-")

/** Séances d'essai placées avant [nowMs] : quelques swings aujourd'hui, puis des séances plus anciennes. */
fun demoClips(nowMs: Long): List<HomeClip> {
    val min = 60_000L
    val day = 24 * 60 * min
    var n = 0
    fun clip(at: Long, club: Club, tempo: Double?, carry: Double? = null, status: String = "ok", progress: Float? = null) =
        HomeClip(
            id = "demo-${n++}",
            createdMs = at,
            club = club,
            summary = if (progress != null) null else SwingSummary(status, tempo, carry, carry?.let { (it * 1.13).toInt() }),
            progress = progress?.let { AnalysisQueue.Progress("Corps et balle…", it) },
        )
    return listOf(
        // Séance en cours (les vraies prises du jour s'y ajoutent).
        clip(nowMs - 4 * min, Club.IRON7, null, progress = .4f),
        clip(nowMs - 7 * min, Club.IRON7, 3.1, 131.4),
        clip(nowMs - 11 * min, Club.IRON7, 2.8, status = "no_ball"),
        clip(nowMs - 16 * min, Club.IRON7, 3.3, 127.8),
        clip(nowMs - 23 * min, Club.IRON7, null, status = "error"),
        // Hier.
        clip(nowMs - day - 62 * min, Club.DRIVER, 3.4, 203.6),
        clip(nowMs - day - 70 * min, Club.DRIVER, 3.6, status = "no_ball"),
        clip(nowMs - day - 78 * min, Club.WOOD3, 3.2),
        clip(nowMs - day - 85 * min, Club.DRIVER, 3.7, 196.2),
        clip(nowMs - day - 91 * min, Club.DRIVER, 3.5),
        // Plus ancien.
        clip(nowMs - 6 * day, Club.PW, 2.9, 92.3),
        clip(nowMs - 6 * day - 9 * min, Club.SW, 2.7),
        clip(nowMs - 13 * day, Club.IRON5, 3.8, 158.7),
        clip(nowMs - 13 * day - 6 * min, Club.HYBRID, 3.6),
        clip(nowMs - 20 * day, Club.IRON9, 3.9),
        clip(nowMs - 27 * day, Club.IRON7, 4.1, 118.5),
    )
}
