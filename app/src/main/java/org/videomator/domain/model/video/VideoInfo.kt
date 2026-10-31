package org.videomator.domain.model.video

import java.io.Serializable

/**
 * Information about a video file, probed with platform APIs
 * (MediaMetadataRetriever).
 */
data class VideoFileInfo(
    val path: String,
    val name: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val fps: Float,
    val rotation: Int,
    val hasAudio: Boolean,
    val sizeBytes: Long,
    val mimeType: String? = null,
    val videoBitRate: Long = 0L,
    val audioBitRate: Long = 0L,
) : Serializable {

    val durationSec: Double
        get() = durationMs / 1000.0

    /** Formatted duration string (m:ss). */
    val formattedDuration: String
        get() {
            val seconds = durationMs / 1000
            val minutes = seconds / 60
            val remainingSeconds = seconds % 60
            return String.format("%d:%02d", minutes, remainingSeconds)
        }

    val sizeMB: Double
        get() = sizeBytes / (1024.0 * 1024.0)

    /** True when the rotation metadata swaps width and height. */
    val swapsDimensions: Boolean
        get() = rotation == 90 || rotation == 270

    /** Display width/height after applying the rotation metadata. */
    val displayWidth: Int
        get() = if (swapsDimensions) height else width

    val displayHeight: Int
        get() = if (swapsDimensions) width else height

    /** Megapixels, useful to pick encoding bitrates. */
    val megapixels: Double
        get() = (displayWidth * displayHeight) / 1_000_000.0
}

/**
 * Output resolution of a video project.
 */
data class VideoResolution(
    val width: Int,
    val height: Int,
) : Serializable {
    companion object {
        val HD_720 = VideoResolution(1280, 720)
        val HD_1080 = VideoResolution(1920, 1080)
        val HD_1440 = VideoResolution(2560, 1440)
        val UHD_4K = VideoResolution(3840, 2160)

        val ALL = listOf(HD_720, HD_1080, HD_1440, UHD_4K)

        /** Picks the standard resolution closest to (but not above) the given size. */
        fun closestTo(width: Int, height: Int): VideoResolution {
            val target = width.toLong() * height
            return ALL.minByOrNull { kotlin.math.abs(it.width.toLong() * it.height - target) }
                ?: HD_1080
        }
    }
}

/**
 * Represents a video container/codec format.
 */
data class VideoFormat(
    val extension: String,
    val mimeType: String,
    val name: String,
    val videoCodec: String,
    val audioCodec: String,
    val isLossless: Boolean = false,
) : Serializable {
    companion object {
        val MP4 = VideoFormat("mp4", "video/mp4", "MP4", "H.264", "AAC")
        val WEBM = VideoFormat("webm", "video/webm", "WebM", "VP9", "Opus")
        val MKV = VideoFormat("mkv", "video/x-matroska", "MKV", "H.264", "AAC")
        val MOV = VideoFormat("mov", "video/quicktime", "MOV", "H.264", "AAC")
        val THREE_GP = VideoFormat("3gp", "video/3gpp", "3GP", "H.263", "AMR")

        /** All supported formats */
        val ALL = listOf(MP4, WEBM, MKV, MOV, THREE_GP)

        /** Formats the exporter can write (H.264/AAC in an MP4 container). */
        val EXPORTABLE = listOf(MP4)

        fun byExtension(extension: String): VideoFormat? =
            ALL.find { it.extension.equals(extension, ignoreCase = true) }

        fun isSupported(extension: String): Boolean = byExtension(extension) != null
    }
}

/**
 * A set of visual transforms applied to a single video file
 * (used by the low-level video processing operations).
 *
 * @property rotation Clockwise rotation in degrees (0, 90, 180, 270)
 * @property flipHorizontal Mirror horizontally
 * @property flipVertical Mirror vertically
 * @property crop Normalized crop window (null = keep full frame)
 * @property scale Target size (null = keep source size)
 * @property brightness -1..1
 * @property contrast 0..2 (1 = unchanged)
 * @property saturation 0..2 (1 = unchanged)
 */
data class VideoTransform(
    val rotation: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val crop: CropRect? = null,
    val scale: VideoResolution? = null,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
) : Serializable {

    /** True when no transform is applied. */
    val isIdentity: Boolean
        get() = rotation == 0 && !flipHorizontal && !flipVertical &&
            crop == null && scale == null &&
            brightness == 0f && contrast == 1f && saturation == 1f

    /**
     * A normalized crop window (0..1 coordinates relative to the source frame).
     */
    data class CropRect(
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
    ) : Serializable
}
