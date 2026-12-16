package app.swinggolf.ui.review

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import app.swinggolf.data.ClipMeta
import app.swinggolf.ui.GlassBackdrop
import app.swinggolf.ui.glassSource
import java.io.File

/** Vitesses de lecture (DESIGN.md §4.2). Les prises sont à 240 i/s avec des horodatages réels : 1× = temps réel. */
val Speeds = listOf(0.25f, 0.5f, 1f)
val SpeedLabels = listOf("0,25×", "0,5×", "1×")
val SpeedDescriptions = listOf("Vitesse un quart", "Vitesse moitié", "Vitesse réelle")

/**
 * Lecteur à l'image près d'une prise. La position est relue à chaque image d'affichage tant que l'écran est
 * visible ; [frame] est l'image affichée.
 */
@Stable
class FramePlayer internal constructor(val meta: ClipMeta, val exo: ExoPlayer) {
    var posMs by mutableLongStateOf(0L)
        internal set
    var playing by mutableStateOf(false)
        internal set
    var speed by mutableFloatStateOf(Speeds[0])
        private set

    val last get() = meta.frameCount - 1
    val durationUs get() = meta.ptsUs.lastOrNull() ?: 0L

    /**
     * Image affichée. Après un seekTo(ms arrondi vers le bas), ExoPlayer montre la première image dont
     * l'horodatage est ≥ position : c'est la dernière image avant position + 1 ms.
     */
    val frame get() = meta.indexAtUs(posMs * 1000 + 999)

    fun seekToFrame(i: Int, pause: Boolean = true) {
        if (pause) exo.pause()
        val ms = meta.ptsUs[i.coerceIn(0, last)] / 1000
        exo.seekTo(ms)
        posMs = ms
    }

    /** Image la plus proche de l'instant [us] (temps de la prise). */
    fun nearestFrame(us: Long): Int {
        val i = meta.indexAtUs(us)
        val next = (i + 1).coerceAtMost(last)
        return if (meta.ptsUs[next] - us < us - meta.ptsUs[i]) next else i
    }

    fun play() = exo.play()
    fun pause() = exo.pause()
    fun toggle() = if (exo.playWhenReady) exo.pause() else exo.play()

    fun setSpeedValue(s: Float) {
        speed = s
        exo.setPlaybackSpeed(s)
    }
}

/** Crée le lecteur d'une prise, le libère en quittant l'écran et le met en pause en arrière-plan. */
@Composable
fun rememberFramePlayer(meta: ClipMeta, file: File, loop: Boolean = true): FramePlayer {
    val ctx = LocalContext.current
    val player = remember(meta.id) {
        val exo = ExoPlayer.Builder(ctx).build().apply {
            setSeekParameters(SeekParameters.EXACT)
            repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            volume = 0f
            setPlaybackSpeed(Speeds[0])
            setMediaItem(MediaItem.fromUri(file.toURI().toString()))
            prepare()
        }
        FramePlayer(meta, exo)
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                player.playing = playWhenReady
            }
        }
        player.exo.addListener(listener)
        onDispose {
            player.exo.removeListener(listener)
            player.exo.release()
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(player, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                withFrameNanos { }
                // Pendant une recherche, ExoPlayer rend déjà la position demandée.
                player.posMs = player.exo.currentPosition
            }
        }
    }
    LifecycleStartEffect(player) { onStopOrDispose { player.pause() } }
    return player
}

/**
 * Image de la vidéo dans une TextureView (une SurfaceView ne peut pas être lue par le verre).
 * La vue remplit [modifier] : lui donner le rapport réel de la prise (ClipMeta.displayW / displayH).
 * Chaque nouvelle image alimente [backdrop] (au plus 30 fois par seconde en lecture, toujours à l'arrêt :
 * le verre correspond alors à l'image figée).
 */
@Composable
fun ClipVideo(player: FramePlayer, backdrop: GlassBackdrop, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier.glassSource(backdrop),
        factory = { c ->
            TextureView(c).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    var surface: Surface? = null

                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                        surface = Surface(st).also { player.exo.setVideoSurface(it) }
                    }

                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) = Unit

                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        surface?.let { player.exo.clearVideoSurface(it); it.release() }
                        surface = null
                        backdrop.clear()
                        return true
                    }

                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                        backdrop.onFrame(this@apply, force = !player.exo.isPlaying)
                    }
                }
            }
        },
    )
}
