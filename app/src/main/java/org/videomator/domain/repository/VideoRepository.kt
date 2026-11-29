package org.videomator.domain.repository

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import org.videomator.domain.model.result.Result
import org.videomator.domain.model.video.VideoFileInfo

/**
 * Repository interface for video file operations.
 *
 * This interface defines the contract for importing and probing video files.
 * Implementations use the Android platform APIs (ContentResolver,
 * MediaMetadataRetriever).
 */
interface VideoRepository {

    /**
     * Imports a video file from a URI into a durable app-local copy.
     *
     * @param context Android context for file access
     * @param uri URI of the video file
     * @return Result containing the path to the imported file
     */
    suspend fun importVideo(context: Context, uri: Uri): Result<String>

    /**
     * Imports a still image file (jpg/png/webp) from a URI into a temporary
     * app-local copy. Used for PiP overlay clips.
     *
     * @param context Android context for file access
     * @param uri URI of the image file
     * @return Result containing the path to the imported file
     */
    suspend fun importImage(context: Context, uri: Uri): Result<String>

    /**
     * Probes a still image file: pixel size and EXIF rotation (duration is 0 —
     * an image has no intrinsic duration).
     *
     * @param filePath Path to the image file
     * @return Result containing the image info
     */
    suspend fun getImageInfo(filePath: String): Result<VideoFileInfo>

    /**
     * Decodes a still image into a Bitmap scaled down to [maxWidth] (aspect
     * ratio kept, EXIF rotation applied).
     *
     * @param filePath Path to the image file
     * @param maxWidth Maximum width of the returned bitmap
     * @return Result containing the decoded bitmap
     */
    suspend fun extractImageFrame(
        filePath: String,
        maxWidth: Int = 320,
    ): Result<Bitmap>

    /**
     * Probes a video file: duration, resolution, rotation, fps, audio presence.
     *
     * @param filePath Path to the video file
     * @return Result containing the video file info
     */
    suspend fun getVideoInfo(filePath: String): Result<VideoFileInfo>

    /**
     * Probes a video file from a URI.
     *
     * @param context Android context
     * @param uri URI of the video file
     * @return Result containing the video file info
     */
    suspend fun getVideoInfo(context: Context, uri: Uri): Result<VideoFileInfo>

    /**
     * Extracts a frame of the video at the given time and returns it as a Bitmap.
     *
     * @param filePath Path to the video file
     * @param timeMs Time of the frame in milliseconds (clamped to the duration)
     * @param maxWidth Maximum width of the returned bitmap (aspect ratio kept)
     * @return Result containing the frame bitmap
     */
    suspend fun extractFrame(
        filePath: String,
        timeMs: Long,
        maxWidth: Int = 320,
    ): Result<Bitmap>
}

/**
 * Repository interface for video project rendering.
 *
 * Implementations render video with the platform codecs
 * (MediaExtractor/MediaCodec/MediaMuxer): no native dependencies.
 */
interface VideoProcessingRepository {

    /**
     * Renders a whole video project (video tracks composited, audio mixed)
     * into a single MP4 file (H.264 video + AAC audio).
     *
     * @param project Project to render (must contain video clips)
     * @param outputPath Destination .mp4 file path
     * @param onProgress Progress callback (0..1)
     * @return Result containing the output file path
     */
    suspend fun renderProjectVideo(
        project: org.videomator.domain.model.audio.Project,
        outputPath: String,
        onProgress: (Float) -> Unit = {},
    ): Result<String>
}

/**
 * Default video export parameters shared by the renderer.
 */
object VideoRenderSpec {
    /** Default output frame rate when the project does not specify one. */
    const val DEFAULT_FPS = 30

    /** Default output width/height when no video clip is present. */
    const val DEFAULT_WIDTH = 1280
    const val DEFAULT_HEIGHT = 720

    /** Target video bitrate for 720p (bits per second). */
    const val BIT_RATE_720P = 5_000_000

    /** Target video bitrate for 1080p (bits per second). */
    const val BIT_RATE_1080P = 12_000_000

    /** Target video bitrate for 1440p/4K (bits per second). */
    const val BIT_RATE_HIGH = 24_000_000

    /** AAC audio bitrate for the exported soundtrack. */
    const val AUDIO_BIT_RATE = 192_000

    /** Picks a target bitrate for the given resolution. */
    fun bitRateFor(width: Int, height: Int): Int {
        val pixels = width.toLong() * height
        return when {
            pixels >= 3840 * 2160 -> BIT_RATE_HIGH
            pixels >= 1920 * 1080 -> BIT_RATE_1080P
            else -> BIT_RATE_720P
        }
    }
}
