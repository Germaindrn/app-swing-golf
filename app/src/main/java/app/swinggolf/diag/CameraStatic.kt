package app.swinggolf.diag

import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK
import android.hardware.camera2.CameraCharacteristics.LENS_FACING_EXTERNAL
import android.hardware.camera2.CameraCharacteristics.LENS_FACING_FRONT
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.media.MediaRecorder
import android.util.Range
import android.util.Size
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Ce que le téléphone déclare pour une caméra (sans l'ouvrir). */
data class CamStatic(
    val id: String,
    /** Absente de cameraIdList : caméra cachée que le fabricant n'annonce pas aux apps. */
    val hidden: Boolean,
    /** Caméra physique faisant partie d'une caméra logique (id de la caméra logique). */
    val physicalOf: String?,
    val facing: String,
    val back: Boolean,
    val level: String,
    val caps: List<String>,
    val manualSensor: Boolean,
    val highSpeedCap: Boolean,
    val focalMm: List<Float>,
    /** Focale en équivalent 24×36 : ~24 mm grand-angle, ~13 ultra grand-angle, > 50 téléobjectif. */
    val eqMm: List<Int>,
    val aeFps: List<Range<Int>>,
    val exposureNs: Range<Long>?,
    val iso: Range<Int>?,
    /** Cadence max d'enregistrement vidéo par définition, d'après la durée minimale d'image. */
    val videoMaxFps: Map<String, Int>,
    /** Modes ralenti : définition → cadences possibles. */
    val highSpeed: Map<Size, List<Range<Int>>>,
    val physicalIds: Set<String>,
) {
    val maxAeFps: Int get() = aeFps.maxOfOrNull { it.upper } ?: 0
    val maxHighSpeedFps: Int get() = highSpeed.values.flatten().maxOfOrNull { it.upper } ?: 0
    val lensName: String
        get() {
            val eq = eqMm.firstOrNull() ?: return "?"
            return when {
                !back -> "avant"
                eq < 18 -> "ultra grand-angle"
                eq < 35 -> "principale"
                else -> "téléobjectif"
            }
        }
}

private val VIDEO_SIZES = listOf(Size(1280, 720), Size(1920, 1080), Size(3840, 2160))

fun readAllCameras(cm: CameraManager): List<CamStatic> {
    val listed = cm.cameraIdList.toList()
    val out = LinkedHashMap<String, CamStatic>()
    fun add(id: String, hidden: Boolean, physicalOf: String?) {
        if (id in out) return
        val ch = try {
            cm.getCameraCharacteristics(id)
        } catch (_: Exception) {
            return
        }
        out[id] = read(id, ch, hidden, physicalOf)
    }
    listed.forEach { add(it, hidden = false, physicalOf = null) }
    // Les fabricants cachent souvent l'ultra grand-angle ou le téléobjectif : on essaie les numéros suivants.
    (0..15).map { it.toString() }.filter { it !in listed }.forEach { add(it, hidden = true, physicalOf = null) }
    out.values.toList().forEach { c -> c.physicalIds.forEach { add(it, hidden = it !in listed, physicalOf = c.id) } }
    return out.values.toList()
}

private fun read(id: String, ch: CameraCharacteristics, hidden: Boolean, physicalOf: String?): CamStatic {
    val facingInt = ch.get(CameraCharacteristics.LENS_FACING)
    val capsInt = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.toList().orEmpty()
    val focal = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.toList().orEmpty()
    val sensor = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
    val diag = sensor?.let { hypot(it.width.toDouble(), it.height.toDouble()) }
    val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)

    val videoMaxFps = LinkedHashMap<String, Int>()
    if (map != null) {
        val recSizes = map.getOutputSizes(MediaRecorder::class.java)?.toSet().orEmpty()
        val yuvSizes = map.getOutputSizes(ImageFormat.YUV_420_888)?.toSet().orEmpty()
        for (s in VIDEO_SIZES) {
            val d = when (s) {
                in recSizes -> map.getOutputMinFrameDuration(MediaRecorder::class.java, s)
                in yuvSizes -> map.getOutputMinFrameDuration(ImageFormat.YUV_420_888, s)
                else -> 0L
            }
            if (d > 0) videoMaxFps["${s.width}×${s.height}"] = (1e9 / d).roundToInt()
        }
    }
    val highSpeed = LinkedHashMap<Size, List<Range<Int>>>()
    if (map != null && CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO in capsInt) {
        try {
            map.highSpeedVideoSizes.sortedBy { it.width * it.height }.forEach { s ->
                highSpeed[s] = map.getHighSpeedVideoFpsRangesFor(s).sortedBy { it.upper }
            }
        } catch (_: Exception) { /* déclaré mais vide */ }
    }

    return CamStatic(
        id = id,
        hidden = hidden,
        physicalOf = physicalOf,
        facing = when (facingInt) {
            LENS_FACING_BACK -> "arrière"
            LENS_FACING_FRONT -> "avant"
            LENS_FACING_EXTERNAL -> "externe"
            else -> "?"
        },
        back = facingInt == LENS_FACING_BACK,
        level = when (ch.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
            CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
            else -> "?"
        },
        caps = capsInt.map(::capName),
        manualSensor = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in capsInt,
        highSpeedCap = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO in capsInt,
        focalMm = focal,
        eqMm = if (diag != null && diag > 0) focal.map { (it * 43.27 / diag).roundToInt() } else emptyList(),
        aeFps = ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.toList().orEmpty()
            .sortedWith(compareBy({ it.upper }, { it.lower })),
        exposureNs = ch.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE),
        iso = ch.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE),
        videoMaxFps = videoMaxFps,
        highSpeed = highSpeed,
        physicalIds = ch.physicalCameraIds,
    )
}

private fun capName(c: Int): String = when (c) {
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE -> "BACKWARD_COMPATIBLE"
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR -> "MANUAL_SENSOR"
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING -> "MANUAL_POST_PROCESSING"
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW -> "RAW"
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_PRIVATE_REPROCESSING -> "PRIVATE_REPROCESSING"
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_READ_SENSOR_SETTINGS -> "READ_SENSOR_SETTINGS"
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BURST_CAPTURE -> "BURST_CAPTURE"
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_YUV_REPROCESSING -> "YUV_REPROCESSING"
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT -> "DEPTH_OUTPUT"
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO -> "CONSTRAINED_HIGH_SPEED_VIDEO"
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MOTION_TRACKING -> "MOTION_TRACKING"
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA -> "LOGICAL_MULTI_CAMERA"
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MONOCHROME -> "MONOCHROME"
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_SECURE_IMAGE_DATA -> "SECURE_IMAGE_DATA"
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_SYSTEM_CAMERA -> "SYSTEM_CAMERA"
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_OFFLINE_PROCESSING -> "OFFLINE_PROCESSING"
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR -> "ULTRA_HIGH_RESOLUTION_SENSOR"
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_REMOSAIC_REPROCESSING -> "REMOSAIC_REPROCESSING"
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT -> "DYNAMIC_RANGE_TEN_BIT"
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_STREAM_USE_CASE -> "STREAM_USE_CASE"
    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_COLOR_SPACE_PROFILES -> "COLOR_SPACE_PROFILES"
    else -> "CAP_$c"
}

fun shutterText(ns: Long?): String {
    if (ns == null || ns <= 0) return "–"
    return if (ns >= 1_000_000_000) "%.1f s".format(ns / 1e9) else "1/${(1e9 / ns).roundToInt()} s"
}
