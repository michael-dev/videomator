package org.videomator.domain.repository

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import org.videomator.domain.model.result.Result
import org.videomator.domain.model.video.VideoFileInfo
import org.videomator.domain.model.video.VideoFormat
import org.videomator.domain.model.video.VideoTransform
import java.io.File

/**
 * Repository interface for video file operations.
 *
 * This interface defines the contract for importing, probing and managing
 * video files. Implementations use the Android platform APIs
 * (ContentResolver, MediaMetadataRetriever).
 */
interface VideoRepository {

    /**
     * Imports a video file from a URI into a temporary location.
     *
     * @param context Android context for file access
     * @param uri URI of the video file
     * @return Result containing the path to the imported file
     */
    suspend fun importVideo(context: Context, uri: Uri): Result<String>

    /**
     * Imports multiple video files.
     *
     * @param context Android context
     * @param uris List of URIs to import
     * @return Result containing list of imported file paths
     */
    suspend fun importMultipleVideo(context: Context, uris: List<Uri>): Result<List<String>>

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

    /**
     * Validates if a file is a supported video format.
     */
    suspend fun validateVideoFile(filePath: String): Result<Boolean>

    /**
     * Validates if a URI points to a supported video format.
     */
    suspend fun validateVideoUri(context: Context, uri: Uri): Result<Boolean>

    /**
     * Deletes a file.
     */
    suspend fun deleteFile(filePath: String): Result<Boolean>

    /**
     * Cleans up temporary files.
     *
     * @return Result containing the number of deleted files
     */
    suspend fun cleanupTempFiles(): Result<Int>

    /**
     * Gets the list of supported video file formats.
     */
    fun getSupportedFormats(): List<VideoFormat>

    /**
     * Checks if a format (extension or MIME type) is supported.
     */
    fun isFormatSupported(format: String): Boolean
}

/**
 * Repository interface for video processing operations.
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

    /**
     * Trims a video file to the given source range (re-encode).
     *
     * @param inputPath Path to the input file
     * @param outputPath Path for the output file
     * @param startMs Start time in milliseconds
     * @param endMs End time in milliseconds
     * @param onProgress Progress callback (0..1)
     */
    suspend fun trimVideo(
        inputPath: String,
        outputPath: String,
        startMs: Long,
        endMs: Long,
        onProgress: (Float) -> Unit = {},
    ): Result<String>

    /**
     * Changes the playback speed of a video (video and audio together).
     *
     * @param speed Speed multiplier (0.25 to 4.0, 1.0 = normal)
     */
    suspend fun changeVideoSpeed(
        inputPath: String,
        outputPath: String,
        speed: Float,
        onProgress: (Float) -> Unit = {},
    ): Result<String>

    /**
     * Applies a visual transform (rotation, flips, crop, scale, color
     * adjustments) to a video file (re-encode).
     */
    suspend fun applyVideoTransform(
        inputPath: String,
        outputPath: String,
        transform: VideoTransform,
        onProgress: (Float) -> Unit = {},
    ): Result<String>

    /**
     * Concatenates video files (re-encode to a common format).
     *
     * @param inputPaths List of input file paths, in order
     * @param outputPath Path for the concatenated file
     */
    suspend fun concatVideos(
        inputPaths: List<String>,
        outputPath: String,
        onProgress: (Float) -> Unit = {},
    ): Result<String>

    /**
     * Extracts the audio track of a video file into a WAV file.
     */
    suspend fun extractAudioFromVideo(
        inputPath: String,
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
