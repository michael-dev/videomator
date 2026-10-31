package org.videomator.data.repository

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.net.Uri
import org.videomator.data.file.TempFileManager
import org.videomator.domain.model.result.MediaError
import org.videomator.domain.model.result.Result
import org.videomator.domain.model.video.VideoFileInfo
import org.videomator.domain.model.video.VideoFormat
import org.videomator.domain.repository.VideoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * Concrete implementation of [VideoRepository].
 *
 * Uses only Android platform APIs: ContentResolver for imports,
 * MediaMetadataRetriever for probing and frame extraction, MediaExtractor
 * for audio-track detection.
 *
 * @property context Android context
 * @property tempFileManager Manager for temporary files
 */
class VideoRepositoryImpl(
    private val context: Context,
    private val tempFileManager: TempFileManager,
) : VideoRepository {

    companion object {
        private const val TAG = "VideoRepositoryImpl"

        /** Supported video MIME types */
        private val SUPPORTED_MIME_TYPES = setOf(
            "video/mp4",
            "video/webm",
            "video/quicktime",
            "video/x-msvideo",
            "video/x-matroska",
            "video/3gpp",
            "video/3gpp2",
            "video/mpeg",
            "video/m4v",
            "video/x-m4v",
            "video/avi",
        )

        /** Supported video extensions */
        private val SUPPORTED_EXTENSIONS = setOf(
            "mp4", "webm", "mov", "mkv", "avi", "3gp", "3g2", "m4v", "mpg", "mpeg", "ts", "mts"
        )
    }

    override fun getSupportedFormats(): List<VideoFormat> = VideoFormat.ALL

    override fun isFormatSupported(format: String): Boolean {
        return SUPPORTED_EXTENSIONS.contains(format.lowercase()) ||
            SUPPORTED_MIME_TYPES.contains(format.lowercase())
    }

    override suspend fun importVideo(context: Context, uri: Uri): Result<String> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                if (uri == Uri.EMPTY) {
                    throw IllegalArgumentException("URI cannot be empty")
                }
                val resolver: ContentResolver = context.contentResolver
                try {
                    resolver.openInputStream(uri)?.use { inputStream ->
                        val mimeType = resolver.getType(uri)?.lowercase()
                        if (mimeType != null &&
                            !mimeType.startsWith("video/") &&
                            !SUPPORTED_MIME_TYPES.contains(mimeType)
                        ) {
                            throw IllegalArgumentException("Unsupported file type: $mimeType")
                        }

                        val tempFile = tempFileManager.createTempFile(
                            prefix = "import_video_",
                            suffix = ".${getExtensionFromMimeType(mimeType)}",
                        )
                        tempFile.outputStream().use { outputStream ->
                            inputStream.copyTo(outputStream)
                        }
                        tempFile.absolutePath
                    } ?: throw IllegalStateException("Could not open input stream for URI")
                } catch (e: SecurityException) {
                    throw IllegalArgumentException("Permission denied for URI: $uri", e)
                }
            }.mapError { error ->
                when (error) {
                    is IllegalArgumentException ->
                        MediaError.VideoError.InvalidFormat(uri.toString(), "video/*")
                    is IllegalStateException ->
                        MediaError.FileError.ReadFailed(uri.toString(), error)
                    is SecurityException ->
                        MediaError.FileError.PermissionDenied(uri.toString(), "READ")
                    else -> MediaError.FileError.ReadFailed(uri.toString(), error)
                }
            }
        }
    }

    override suspend fun importMultipleVideo(
        context: Context,
        uris: List<Uri>,
    ): Result<List<String>> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                uris.map { uri -> importVideo(context, uri).getOrThrow() }
            }.mapError { error ->
                when (error) {
                    is MediaError -> error
                    else -> MediaError.FileError.ReadFailed("", error)
                }
            }
        }
    }

    override suspend fun getVideoInfo(filePath: String): Result<VideoFileInfo> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                probe(MediaMetadataRetriever().apply { setDataSource(filePath) }, filePath)
            }.mapError { error ->
                MediaError.VideoError.DecodingFailed(filePath, error)
            }
        }
    }

    override suspend fun getVideoInfo(context: Context, uri: Uri): Result<VideoFileInfo> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    probe(retriever, uri.toString()).copy(
                        path = uri.toString(),
                        name = displayNameOf(context, uri) ?: "video",
                        sizeBytes = sizeOf(context, uri),
                    )
                } finally {
                    retriever.release()
                }
            }.mapError { error ->
                MediaError.VideoError.DecodingFailed(uri.toString(), error)
            }
        }
    }

    /**
     * Probes a video with MediaMetadataRetriever + MediaExtractor.
     */
    private fun probe(retriever: MediaMetadataRetriever, path: String): VideoFileInfo {
        fun meta(key: Int): String? =
            try {
                retriever.extractMetadata(key)
            } catch (e: Exception) {
                null
            }

        val durationMs = meta(MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull() ?: 0L
        var width = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            ?.toIntOrNull() ?: 0
        var height = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            ?.toIntOrNull() ?: 0
        val rotation = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
            ?.toIntOrNull() ?: 0
        val fps = meta(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
            ?.toFloatOrNull() ?: 0f
        val mimeType = meta(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)

        // width/height stay RAW here; VideoFileInfo.displayWidth/Height
        // apply the rotation swap (do not swap twice).

        val hasAudio = meta(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes" ||
            hasAudioTrack(path)

        val bitRate = meta(MediaMetadataRetriever.METADATA_KEY_BITRATE)
            ?.toLongOrNull() ?: 0L

        val file = File(path)
        return VideoFileInfo(
            path = path,
            name = file.nameWithoutExtension.ifBlank { "video" },
            durationMs = durationMs,
            width = width,
            height = height,
            fps = fps,
            rotation = rotation,
            hasAudio = hasAudio,
            sizeBytes = if (file.exists()) file.length() else 0L,
            mimeType = mimeType,
            videoBitRate = bitRate,
        )
    }

    /** Scans the container tracks for an audio track (robust across containers). */
    private fun hasAudioTrack(path: String): Boolean {
        return try {
            if (!File(path).exists()) return false
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(path)
                var found = false
                for (i in 0 until extractor.trackCount) {
                    val mime = extractor.getTrackFormat(i)
                        .getString(android.media.MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("audio/")) {
                        found = true
                        break
                    }
                }
                found
            } finally {
                extractor.release()
            }
        } catch (e: Exception) {
            false
        }
    }

    override suspend fun extractFrame(
        filePath: String,
        timeMs: Long,
        maxWidth: Int,
    ): Result<Bitmap> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(filePath)
                    val durationMs = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_DURATION,
                    )?.toLongOrNull() ?: Long.MAX_VALUE
                    val clampedMs = timeMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
                    val frame = retriever.getFrameAtTime(
                        clampedMs * 1000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    ) ?: throw IllegalStateException("No frame at ${clampedMs}ms in $filePath")
                    scaleToWidth(frame, maxWidth)
                } finally {
                    retriever.release()
                }
            }.mapError { error ->
                MediaError.VideoError.ThumbnailFailed(filePath, error)
            }
        }
    }

    /** Scales a bitmap down to [maxWidth] keeping the aspect ratio. */
    private fun scaleToWidth(src: Bitmap, maxWidth: Int): Bitmap {
        if (src.width <= maxWidth || src.width == 0) return src
        val ratio = maxWidth.toFloat() / src.width
        val h = (src.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, maxWidth, h, true)
    }

    override suspend fun validateVideoFile(filePath: String): Result<Boolean> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                val file = File(filePath)
                if (!file.exists()) return@runCatchingSuspend false
                val ext = file.extension.lowercase()
                if (SUPPORTED_EXTENSIONS.contains(ext)) return@runCatchingSuspend true
                // Fall back to sniffing the container
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(filePath)
                    val mime = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_MIMETYPE,
                    )
                    mime?.startsWith("video/") == true
                } catch (e: Exception) {
                    false
                } finally {
                    retriever.release()
                }
            }.mapError { error -> MediaError.VideoError.DecodingFailed(filePath, error) }
        }
    }

    override suspend fun validateVideoUri(context: Context, uri: Uri): Result<Boolean> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                val mime = context.contentResolver.getType(uri)?.lowercase()
                if (mime != null) {
                    return@runCatchingSuspend(
                        mime.startsWith("video/") || SUPPORTED_MIME_TYPES.contains(mime)
                    )
                }
                // No MIME type: try the display name extension
                val name = displayNameOf(context, uri) ?: return@runCatchingSuspend false
                SUPPORTED_EXTENSIONS.contains(name.substringAfterLast('.', "").lowercase())
            }.mapError { error -> MediaError.VideoError.DecodingFailed(uri.toString(), error) }
        }
    }

    override suspend fun deleteFile(filePath: String): Result<Boolean> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                val file = File(filePath)
                if (file.exists()) {
                    file.delete()
                }
                true
            }.mapError { error -> MediaError.FileError.WriteFailed(filePath, error) }
        }
    }

    override suspend fun cleanupTempFiles(): Result<Int> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                tempFileManager.cleanup()
            }.mapError { error -> MediaError.FileError.WriteFailed("", error) }
        }
    }

    private fun displayNameOf(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun sizeOf(context: Context, uri: Uri): Long {
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                if (index >= 0 && cursor.moveToFirst()) cursor.getLong(index) else 0L
            } ?: 0L
        } catch (e: Exception) {
            0L
        }
    }

    private fun getExtensionFromMimeType(mimeType: String?): String {
        return when (mimeType?.lowercase()) {
            "video/mp4", "video/m4v", "video/x-m4v" -> "mp4"
            "video/webm" -> "webm"
            "video/quicktime" -> "mov"
            "video/x-matroska" -> "mkv"
            "video/x-msvideo", "video/avi" -> "avi"
            "video/3gpp" -> "3gp"
            "video/3gpp2" -> "3g2"
            "video/mpeg" -> "mpg"
            "video/ts" -> "ts"
            else -> "mp4"
        }
    }
}
