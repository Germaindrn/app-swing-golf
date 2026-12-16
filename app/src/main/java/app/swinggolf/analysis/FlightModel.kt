package app.swinggolf.analysis

import app.swinggolf.data.Club
import app.swinggolf.data.ClipMeta
import app.swinggolf.data.Flight
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Du suivi 2D de la balle à une trajectoire 3D, puis au vol complet.
 *
 * Repère caméra (pixels de l'image droite) : X vers la droite, Y vers le bas, Z dans l'axe de visée.
 * On suppose le téléphone derrière la balle, visant la cible, sans roulis.
 */
object FlightModel {
    private const val BALL_D = 0.04267 // diamètre réglementaire (m)
    private const val G = 9.81
    private const val RHO = 1.225
    private const val MASS = 0.04593
    private val AREA = PI * (BALL_D / 2) * (BALL_D / 2)

    // Vitesse de balle (m/s) et angle de départ typiques d'un amateur, si la mesure échoue.
    private fun typical(c: Club): Pair<Double, Double> = when (c) {
        Club.DRIVER -> 63.0 to 12.0
        Club.WOOD3 -> 58.0 to 11.0
        Club.HYBRID -> 54.0 to 13.0
        Club.IRON5 -> 51.0 to 14.0
        Club.IRON7 -> 47.0 to 17.0
        Club.IRON9 -> 42.0 to 21.0
        Club.PW -> 39.0 to 25.0
        Club.SW -> 30.0 to 30.0
    }

    class Result(val flight: Flight, val tracer: List<Pair<Double, Double>>)

    fun estimate(rest: Candidate, seen: List<Seen>, meta: ClipMeta, impact: Int): Result {
        val w = meta.displayW.toDouble()
        val h = meta.displayH.toDouble()
        val f = meta.focalPx
        val cx = w / 2
        val cy = h / 2
        val pitch = Math.toRadians(meta.pitchDeg)
        // Gravité dans le repère caméra (vers le bas du monde).
        val ay = G * cos(pitch)
        val az = -G * sin(pitch)

        val z0 = f * BALL_D / rest.d
        val x0 = (rest.x - cx) * z0 / f
        val y0 = (rest.y - cy) * z0 / f
        val t0 = meta.ptsUs[impact] / 1e6

        // Les 0,12 premières secondes : la traînée n'a pas encore beaucoup ralenti la balle.
        val pts = seen.filter { meta.ptsUs[it.i] / 1e6 - t0 <= 0.12 }

        // Moindres carrés linéaires sur la vitesse (vx, vy, vz) : chaque point donne trois équations
        // (position x, position y, diamètre apparent), linéaires une fois multipliées par la profondeur.
        val ata = Array(3) { DoubleArray(3) }
        val atb = DoubleArray(3)
        fun addRow(a: DoubleArray, b: Double, wt: Double) {
            for (r in 0..2) {
                for (c in 0..2) ata[r][c] += wt * a[r] * a[c]
                atb[r] += wt * a[r] * b
            }
        }
        for (p in pts) {
            val t = meta.ptsUs[p.i] / 1e6 - t0
            if (t <= 0) continue
            val zg = z0 + 0.5 * az * t * t
            val u = p.x - cx
            val v = p.y - cy
            addRow(doubleArrayOf(-f * t, 0.0, u * t), f * x0 - u * zg, 1.0)
            addRow(doubleArrayOf(0.0, -f * t, v * t), f * (y0 + 0.5 * ay * t * t) - v * zg, 1.0)
            // Même échelle d'erreur que les positions (1 px × profondeur), mais le diamètre est plus bruité.
            addRow(doubleArrayOf(0.0, 0.0, p.d * t), f * BALL_D - p.d * zg, 0.3)
        }
        val vel = if (pts.size >= 4) solve3(ata, atb) else null

        var measured = false
        var speed: Double
        var launch: Double
        var dir: Double
        val typ = typical(meta.club)
        if (vel != null) {
            val (vx, vy, vz) = vel
            val right = vx
            val up = -vy * cos(pitch) + vz * sin(pitch)
            val fwd = vz * cos(pitch) + vy * sin(pitch)
            speed = sqrt(vx * vx + vy * vy + vz * vz)
            launch = Math.toDegrees(atan2(up, hypot(fwd, right)))
            dir = Math.toDegrees(atan2(right, fwd))
            measured = speed in 12.0..90.0 && launch in -5.0..50.0 && fwd > 0
        } else {
            speed = 0.0; launch = 0.0; dir = 0.0
        }
        if (!measured) {
            // Direction seule, d'après le déplacement horizontal à l'image si on a vu la balle.
            dir = seen.lastOrNull()?.let { last ->
                val lz = f * BALL_D / last.d
                val lx = (last.x - cx) * lz / f
                Math.toDegrees(atan2(lx - x0, (lz - z0).coerceAtLeast(0.5)))
            }?.coerceIn(-15.0, 15.0) ?: 0.0
            speed = typ.first
            launch = typ.second
        }

        val path = simulate(speed, launch, meta.club.spinRpm)
        val carry = path.last().first
        val apex = path.maxOf { it.second }

        // Projection de la trajectoire simulée dans l'image, à partir du dernier point vu.
        val tLast = seen.lastOrNull()?.let { meta.ptsUs[it.i] / 1e6 - t0 } ?: 0.0
        val dr = Math.toRadians(dir)
        val tracer = mutableListOf<Pair<Double, Double>>()
        for ((k, p) in path.withIndex()) {
            if (k * DT_OUT < tLast) continue
            val s = p.first
            val up = p.second
            val r = s * sin(dr)
            val fw = s * cos(dr)
            // Monde -> caméra : droite = X ; haut = (0, -cos, sin) ; avant = (0, sin, cos).
            val xc = x0 + r
            val yc = y0 - up * cos(pitch) + fw * sin(pitch)
            val zc = z0 + up * sin(pitch) + fw * cos(pitch)
            if (zc < 0.5) continue
            tracer += ((cx + f * xc / zc) / w) to ((cy + f * yc / zc) / h)
        }

        return Result(
            Flight(
                ballSpeed = speed,
                launchDeg = launch,
                dirDeg = dir,
                carryM = carry,
                apexM = apex,
                clubSpeed = speed / meta.club.smash,
                measured = measured,
            ),
            tracer,
        )
    }

    private const val DT_OUT = 0.02

    /**
     * Vol dans le plan vertical : traînée et portance dues à l'effet rétro.
     * Coefficients ajustés sur les moyennes TrackMan du circuit PGA (écart ~5 % du driver au PW).
     * Renvoie des points (distance horizontale, hauteur) toutes les 0,02 s jusqu'au retour au sol.
     */
    fun simulate(speed: Double, launchDeg: Double, spinRpm: Double): List<Pair<Double, Double>> {
        val dt = 0.002
        var w = spinRpm * 2 * PI / 60
        var x = 0.0
        var y = 0.0
        var vx = speed * cos(Math.toRadians(launchDeg))
        var vy = speed * sin(Math.toRadians(launchDeg))
        var t = 0.0
        var nextOut = 0.0
        val out = mutableListOf(0.0 to 0.0)
        val k0 = 0.5 * RHO * AREA / MASS
        while (t < 15) {
            val sp = hypot(vx, vy).coerceAtLeast(0.1)
            val s = (BALL_D / 2) * w / sp
            val cd = 0.21 + 0.3 * s
            val cl = 0.4 * (1 - exp(-5 * s))
            val k = k0 * sp
            val ax = -k * (cd * vx + cl * vy)
            val ay = -G + k * (cl * vx - cd * vy)
            vx += ax * dt
            vy += ay * dt
            x += vx * dt
            y += vy * dt
            t += dt
            w *= exp(-dt / 25)
            if (y < 0 && t > 0.1) {
                out += x to 0.0
                break
            }
            if (t >= nextOut + DT_OUT) {
                nextOut += DT_OUT
                out += x to y
            }
        }
        return out
    }

    /** Résout un système 3×3 (Cramer) ; null s'il est mal conditionné. */
    private fun solve3(a: Array<DoubleArray>, b: DoubleArray): Triple<Double, Double, Double>? {
        fun det(m: Array<DoubleArray>) =
            m[0][0] * (m[1][1] * m[2][2] - m[1][2] * m[2][1]) -
                m[0][1] * (m[1][0] * m[2][2] - m[1][2] * m[2][0]) +
                m[0][2] * (m[1][0] * m[2][1] - m[1][1] * m[2][0])
        val d = det(a)
        if (kotlin.math.abs(d) < 1e-12) return null
        fun col(c: Int) = Array(3) { r -> DoubleArray(3) { k -> if (k == c) b[r] else a[r][k] } }
        return Triple(det(col(0)) / d, det(col(1)) / d, det(col(2)) / d)
    }
}
