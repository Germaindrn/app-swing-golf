package app.swinggolf.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import android.view.TextureView
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * Verre liquide pour les contrôles posés sur la vidéo (DESIGN.md §0).
 *
 * Le fond du verre est une copie réduite (1/6) de la vidéo affichée, prise dans le TextureView
 * au plus 30 fois par seconde : à 240 i/s, une image sur 8. Chaque élément de verre dessine
 * ce fond flouté, avec une réfraction sur les bords (le décor se courbe comme sous une lentille)
 * et un reflet fin, puis le teinte avec le scrim pour garder le texte lisible (≥ 4,5:1).
 * Android < 13 (pas d'AGSL) ou pas encore d'image : scrim uni.
 */

/** Ce qu'il y a derrière le verre : la dernière image réduite de la vidéo et sa place à l'écran. */
@Stable
class GlassBackdrop {
    /** Dernière image réduite ; null tant que la vidéo n'a rien affiché. */
    var image by mutableStateOf<Bitmap?>(null)
        private set
    /** Rectangle de la vidéo dans la fenêtre (coordonnées racine), là où [image] est étalée. */
    var bounds by mutableStateOf(Rect.Zero)

    private val buffers = arrayOfNulls<Bitmap>(2)
    private var current = 0
    private var lastMs = 0L

    /**
     * À appeler depuis TextureView.SurfaceTextureListener.onSurfaceTextureUpdated.
     * Ne copie qu'une image toutes les [intervalMs] (33 ms ≈ 30 i/s) ; [force] ignore la cadence
     * (image fixe après un déplacement image par image).
     */
    fun onFrame(view: TextureView, intervalMs: Long = 33, force: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        if (!force && now - lastMs < (intervalOverrideMs ?: intervalMs)) return
        if (view.width <= 0 || view.height <= 0 || !view.isAvailable) return
        lastMs = now
        val t0 = SystemClock.elapsedRealtimeNanos()
        val w = (view.width / SCALE).coerceAtLeast(1)
        val h = (view.height / SCALE).coerceAtLeast(1)
        // Deux images en alternance : on n'écrit jamais dans celle que le GPU est en train de dessiner.
        current = 1 - current
        val bmp = buffers[current]?.takeIf { it.width == w && it.height == h }
            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { buffers[current] = it }
        view.getBitmap(bmp)
        image = bmp
        if (statsEnabled) stats(now, SystemClock.elapsedRealtimeNanos() - t0)
    }

    private var statsFrom = 0L
    private var statsCount = 0
    private var statsNs = 0L

    /** Mesure de test : copies par seconde et coût moyen de la copie (thread principal). */
    private fun stats(now: Long, ns: Long) {
        if (statsFrom == 0L) statsFrom = now
        statsCount++
        statsNs += ns
        if (now - statsFrom >= 1000) {
            android.util.Log.i(
                "Glass",
                "verre : %d copies/s, copie %.2f ms en moyenne".format(java.util.Locale.ROOT, statsCount * 1000 / (now - statsFrom), statsNs / 1e6 / statsCount),
            )
            statsFrom = now; statsCount = 0; statsNs = 0
        }
    }

    /** Plus de vidéo (surface détruite) : le verre retombe sur le scrim. */
    fun clear() {
        image = null
    }

    companion object {
        /** Réduction de l'image copiée : 1/6 suffit, le verre la floute de toute façon. */
        const val SCALE = 6

        /** Test (build debug) : impose l'intervalle entre deux copies ; 0 = à chaque image affichée. */
        @Volatile var intervalOverrideMs: Long? = null
        /** Test (build debug) : journalise le nombre de copies par seconde et leur coût. */
        @Volatile var statsEnabled = false
    }
}

/** Fond de verre de l'écran courant (null hors des écrans vidéo). */
val LocalGlassBackdrop = staticCompositionLocalOf<GlassBackdrop?> { null }

/** À poser sur la vue vidéo (TextureView) : indique au verre où se trouve l'image. */
fun Modifier.glassSource(backdrop: GlassBackdrop): Modifier =
    onGloballyPositioned { backdrop.bounds = it.boundsInRoot() }

/**
 * Dessine le verre liquide derrière le contenu de l'élément.
 * [cornerRadius] : Dp.Infinity pour une gélule ; sinon un rayon de DESIGN.md (12 pour un panneau).
 */
fun Modifier.liquidGlass(
    backdrop: GlassBackdrop?,
    cornerRadius: Dp = Dp.Infinity,
): Modifier = composed {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val shader = remember { if (Build.VERSION.SDK_INT >= 33) GlassShader() else null }
    this
        .onGloballyPositioned { origin = it.positionInRoot() }
        .drawBehind {
            val r = if (cornerRadius == Dp.Infinity) size.minDimension / 2f
            else cornerRadius.toPx().coerceAtMost(size.minDimension / 2f)
            val img = backdrop?.image
            val b = backdrop?.bounds ?: Rect.Zero
            if (shader == null || img == null || b.width <= 0f || b.height <= 0f) {
                drawRoundRect(Ui.Scrim, cornerRadius = CornerRadius(r))
                return@drawBehind
            }
            if (Build.VERSION.SDK_INT >= 33) {
                val brush = shader.brush(
                    img = img,
                    width = size.width,
                    height = size.height,
                    radius = r,
                    originX = (origin.x - b.left) * img.width / b.width,
                    originY = (origin.y - b.top) * img.height / b.height,
                    scale = img.width / b.width,
                    density = density,
                )
                drawRect(brush)
            }
        }
}

/** Surface de verre prête à l'emploi : verre + découpe + texte clair. Lit [LocalGlassBackdrop]. */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = Dp.Infinity,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape: Shape = if (cornerRadius == Dp.Infinity) Radius.pill
    else if (cornerRadius == 0.dp) RectangleShape
    else androidx.compose.foundation.shape.RoundedCornerShape(cornerRadius)
    CompositionLocalProvider(LocalContentColor provides Ui.OnVideo) {
        Box(
            modifier
                .liquidGlass(LocalGlassBackdrop.current, cornerRadius)
                .clip(shape),
            content = content,
        )
    }
}

@RequiresApi(33)
private class GlassShader {
    private val shader = RuntimeShader(AGSL)
    private val tint = Ui.Scrim
    private val base = Ui.VideoBg

    fun brush(
        img: Bitmap,
        width: Float,
        height: Float,
        radius: Float,
        originX: Float,
        originY: Float,
        scale: Float,
        density: Float,
    ): ShaderBrush {
        val src = BitmapShader(img, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        src.filterMode = BitmapShader.FILTER_MODE_LINEAR
        shader.setInputShader("backdrop", src)
        shader.setFloatUniform("size", width, height)
        shader.setFloatUniform("radius", radius)
        shader.setFloatUniform("origin", originX, originY)
        shader.setFloatUniform("k", scale)
        shader.setFloatUniform("imgSize", img.width.toFloat(), img.height.toFloat())
        shader.setFloatUniform("bezel", minOf(radius, 18f * density).coerceAtLeast(1f))
        shader.setFloatUniform("refraction", 14f * density)
        shader.setFloatUniform("blur", 1.6f)
        shader.setFloatUniform("rim", 1.25f * density)
        shader.setFloatUniform("tint", tint.red, tint.green, tint.blue, tint.alpha)
        shader.setFloatUniform("base", base.red, base.green, base.blue, 1f)
        return ShaderBrush(shader)
    }

    companion object {
        // Couleurs non prémultipliées en entrée ; sortie prémultipliée (attendue par Skia).
        private const val AGSL = """
uniform shader backdrop;
uniform float2 size;
uniform float radius;
uniform float2 origin;
uniform float k;
uniform float2 imgSize;
uniform float bezel;
uniform float refraction;
uniform float blur;
uniform float rim;
uniform float4 tint;
uniform float4 base;

float sdBox(float2 q, float2 b, float r) {
    float2 d = abs(q) - b + r;
    return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0) - r;
}

float3 tap(float2 ip) {
    float inside = step(0.0, ip.x) * step(0.0, ip.y) * step(ip.x, imgSize.x) * step(ip.y, imgSize.y);
    float3 c = float3(backdrop.eval(clamp(ip, float2(0.5), imgSize - 0.5)).rgb);
    return mix(base.rgb, c, inside);
}

half4 main(float2 p) {
    float2 c = size * 0.5;
    float2 q = p - c;
    float d = sdBox(q, c, radius);
    float alpha = clamp(0.5 - d, 0.0, 1.0);
    if (alpha <= 0.0) return half4(0.0);

    // Normale sortante du bord, par différences finies sur la distance signée.
    float2 g = float2(sdBox(q + float2(1.0, 0.0), c, radius) - sdBox(q - float2(1.0, 0.0), c, radius),
                      sdBox(q + float2(0.0, 1.0), c, radius) - sdBox(q - float2(0.0, 1.0), c, radius));
    float gl = length(g);
    float2 n = gl > 0.0001 ? g / gl : float2(0.0, -1.0);

    // Profil de lentille : 0 au centre, 1 sur le bord ; le décor proche du bord est tiré vers l'extérieur.
    float t = clamp(1.0 + d / bezel, 0.0, 1.0);
    float bend = 1.0 - sqrt(max(1.0 - t * t, 0.0));
    float2 ip = origin + (p + n * refraction * bend) * k;

    // Flou 3 × 3 pondéré sur l'image réduite (déjà lissée par le filtrage bilinéaire).
    float b = blur;
    float3 col = tap(ip) * 0.25;
    col += (tap(ip + float2(b, 0.0)) + tap(ip - float2(b, 0.0)) + tap(ip + float2(0.0, b)) + tap(ip - float2(0.0, b))) * 0.125;
    col += (tap(ip + float2(b, b)) + tap(ip + float2(-b, b)) + tap(ip + float2(b, -b)) + tap(ip - float2(b, b))) * 0.0625;

    // Teinte scrim : contraste du texte garanti même sur un ciel clair.
    col = mix(col, tint.rgb, tint.a);

    // Reflet : liseré fin, plus vif sur les bords qui font face à la lumière (haut-gauche et bas-droit).
    float edge = 1.0 - smoothstep(0.0, rim, -d);
    float facing = abs(dot(n, float2(-0.7071, -0.7071)));
    col += float3(edge * (0.10 + 0.45 * facing * facing) + bend * 0.06);

    col = clamp(col, 0.0, 1.0);
    return half4(half3(col * alpha), half(alpha));
}
"""
    }
}
