package app.swinggolf.analysis

import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import app.swinggolf.data.ClipMeta
import kotlin.math.abs

/** Tampons réutilisés d'une image à l'autre (une image décodée fait plusieurs Mo). */
class FrameBuffers {
    var y = ByteArray(0)
    var u = ByteArray(0)
    var v = ByteArray(0)
}

/**
 * Une image décodée, vue « droite » (rotation appliquée) : (xd, yd) sont des coordonnées de l'image
 * affichée, converties à la volée vers l'image brute du capteur.
 * Valable seulement pendant l'appel à onFrame : les tampons sont réutilisés pour l'image suivante.
 */
class YuvFrame(img: Image, private val rot: Int, bufs: FrameBuffers, val hasColor: Boolean) {
    private val crop = img.cropRect
    val rawW = crop.width()
    val rawH = crop.height()
    val w = if (rot % 180 == 0) rawW else rawH
    val h = if (rot % 180 == 0) rawH else rawW

    private val yRow: Int
    private val yPix: Int
    private val y: ByteArray
    private val uRow: Int
    private val uPix: Int
    private val u: ByteArray
    private val vRow: Int
    private val vPix: Int
    private val v: ByteArray

    init {
        fun copy(p: Image.Plane, old: ByteArray): ByteArray {
            val b = p.buffer.duplicate()
            b.rewind()
            val arr = if (old.size >= b.remaining()) old else ByteArray(b.remaining())
            b.get(arr, 0, b.remaining())
            return arr
        }
        val pl = img.planes
        yRow = pl[0].rowStride; yPix = pl[0].pixelStride
        uRow = pl[1].rowStride; uPix = pl[1].pixelStride
        vRow = pl[2].rowStride; vPix = pl[2].pixelStride
        bufs.y = copy(pl[0], bufs.y)
        if (hasColor) {
            bufs.u = copy(pl[1], bufs.u)
            bufs.v = copy(pl[2], bufs.v)
        }
        y = bufs.y; u = bufs.u; v = bufs.v
    }

    private fun rx(xd: Int, yd: Int) = when (rot) {
        90 -> yd
        180 -> rawW - 1 - xd
        270 -> rawW - 1 - yd
        else -> xd
    }

    private fun ry(xd: Int, yd: Int) = when (rot) {
        90 -> rawH - 1 - xd
        180 -> rawH - 1 - yd
        270 -> xd
        else -> yd
    }

    /** Luminance 0–255 au point (xd, yd) de l'image droite. */
    fun lum(xd: Int, yd: Int): Int {
        val xr = rx(xd, yd) + crop.left
        val yr = ry(xd, yd) + crop.top
        return y[yr * yRow + xr * yPix].toInt() and 0xFF
    }

    /** Écart à un gris neutre (0 = blanc/gris pur), pour distinguer une balle blanche du décor coloré. */
    fun chroma(xd: Int, yd: Int): Int {
        val xr = (rx(xd, yd) + crop.left) / 2
        val yr = (ry(xd, yd) + crop.top) / 2
        val uu = (u.getOrElse(yr * uRow + xr * uPix) { 128.toByte() }.toInt() and 0xFF) - 128
        val vv = (v.getOrElse(yr * vRow + xr * vPix) { 128.toByte() }.toInt() and 0xFF) - 128
        return abs(uu) + abs(vv)
    }

    /** Image droite réduite à la largeur demandée, pour la détection du corps. */
    fun toBitmap(targetW: Int): Bitmap {
        val scale = w.toFloat() / targetW
        val th = (h / scale).toInt()
        val px = IntArray(targetW * th)
        for (j in 0 until th) {
            val yd = (j * scale).toInt().coerceAtMost(h - 1)
            for (i in 0 until targetW) {
                val xd = (i * scale).toInt().coerceAtMost(w - 1)
                val xr = rx(xd, yd) + crop.left
                val yr = ry(xd, yd) + crop.top
                val yy = (y[yr * yRow + xr * yPix].toInt() and 0xFF) - 16
                val ci = (yr / 2)
                val cj = (xr / 2)
                val uu = (u.getOrElse(ci * uRow + cj * uPix) { 128.toByte() }.toInt() and 0xFF) - 128
                val vv = (v.getOrElse(ci * vRow + cj * vPix) { 128.toByte() }.toInt() and 0xFF) - 128
                val c = 1.164f * yy
                val r = (c + 1.596f * vv).toInt().coerceIn(0, 255)
                val g = (c - 0.392f * uu - 0.813f * vv).toInt().coerceIn(0, 255)
                val b = (c + 2.017f * uu).toInt().coerceIn(0, 255)
                px[j * targetW + i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(px, targetW, th, Bitmap.Config.ARGB_8888)
    }
}

object FrameDecoder {
    /**
     * Décode les images [from, to] du clip, dans l'ordre, et appelle onFrame(index, image).
     * onFrame renvoie false pour arrêter.
     */
    fun decode(
        path: String,
        meta: ClipMeta,
        from: Int,
        to: Int,
        color: (Int) -> Boolean = { true },
        onFrame: (Int, YuvFrame) -> Boolean,
    ) {
        val bufs = FrameBuffers()
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(path)
            val track = (0 until ex.trackCount).first {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            }
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val mime = fmt.getString(MediaFormat.KEY_MIME)!!
            fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            val dec = MediaCodec.createDecoderByType(mime)
            codec = dec
            dec.configure(fmt, null, null, 0)
            dec.start()
            if (from > 0) ex.seekTo(meta.ptsUs[from.coerceAtMost(meta.frameCount - 1)], MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            while (true) {
                if (!inputDone) {
                    val ii = dec.dequeueInputBuffer(5000)
                    if (ii >= 0) {
                        val buf = dec.getInputBuffer(ii)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            dec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = dec.dequeueOutputBuffer(info, 5000)
                if (oi >= 0) {
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    var keepGoing = true
                    if (info.size > 0 || !eos) {
                        val idx = nearestIndex(meta, info.presentationTimeUs)
                        if (idx > to) keepGoing = false
                        else if (idx >= from) {
                            val img = dec.getOutputImage(oi)
                            if (img != null) {
                                val frame = YuvFrame(img, meta.rotation, bufs, color(idx))
                                img.close()
                                keepGoing = onFrame(idx, frame)
                            }
                        }
                    }
                    dec.releaseOutputBuffer(oi, false)
                    if (eos || !keepGoing) break
                }
            }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            ex.release()
        }
    }

    private fun nearestIndex(meta: ClipMeta, us: Long): Int {
        val i = meta.indexAtUs(us)
        val next = i + 1
        return if (next < meta.frameCount && abs(meta.ptsUs[next] - us) < abs(meta.ptsUs[i] - us)) next else i
    }
}
