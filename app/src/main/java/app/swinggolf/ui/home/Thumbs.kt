package app.swinggolf.ui.home

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import app.swinggolf.data.ClipMeta
import app.swinggolf.data.ClipStore
import app.swinggolf.ui.Radius
import app.swinggolf.ui.Skeleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Vignette 16:9, rayon 12, recadrée au centre. Tant que l'image n'est pas lue (ou pas encore
 * écrite par l'analyse), un skeleton aux mêmes dimensions la remplace.
 * [sharp] : image tirée de la vidéo à la largeur demandée (gros plan), sinon la vignette jpg.
 */
@Composable
fun SwingThumb(store: ClipStore?, id: String, version: Int, modifier: Modifier, sharpWidth: Int = 0) {
    val bmp by produceState<ImageBitmap?>(null, id, version, sharpWidth) {
        value = if (store == null) null else withContext(Dispatchers.IO) {
            val frame = if (sharpWidth > 0) store.get(id)?.let { videoFrame(store, it, sharpWidth) } else null
            (frame ?: store.thumb(id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath) })
                ?.asImageBitmap()
        }
    }
    val m = modifier.aspectRatio(16f / 9).clip(Radius.thumb)
    val b = bmp
    if (b == null) Skeleton(m) else Image(b, contentDescription = null, modifier = m, contentScale = ContentScale.Crop)
}

/** Image de la vidéo au même instant que la vignette (une demi-seconde avant l'impact). */
private fun videoFrame(store: ClipStore, meta: ClipMeta, width: Int): Bitmap? = runCatching {
    val n = meta.frameCount
    if (n == 0) return null
    val at = (if (meta.triggerIndex >= 0) meta.triggerIndex - meta.fps / 2 else n / 2).coerceIn(0, n - 1)
    val r = MediaMetadataRetriever()
    try {
        r.setDataSource(store.video(meta.id).absolutePath)
        val h = width * meta.displayH / meta.displayW
        val raw = r.getScaledFrameAtTime(meta.ptsUs[at], MediaMetadataRetriever.OPTION_CLOSEST_SYNC, width, h)
            ?: return null
        // Selon les versions, l'image sort avant ou après la rotation : on la redresse si son sens ne colle pas.
        val wantPortrait = meta.displayH > meta.displayW
        val isPortrait = raw.height > raw.width
        if (wantPortrait == isPortrait || abs(raw.width - raw.height) < 2 || meta.rotation == 0) raw
        else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(meta.rotation.toFloat()) }, true)
    } finally {
        r.release()
    }
}.getOrNull()
