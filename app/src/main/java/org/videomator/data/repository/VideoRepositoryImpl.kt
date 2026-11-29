package org.videomator.data.repository

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.net.Uri
import org.videomator.data.file.TempFileManager
import org.videomator.domain.model.result.MediaError
import org.videomator.domain.model.result.Result
import org.videomator.domain.model.video.VideoFileInfo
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

        /** Supported still-image extensions (PiP overlay imports) */
        private val SUPPORTED_IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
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


    override suspend fun importImage(context: Context, uri: Uri): Result<String> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                if (uri == Uri.EMPTY) {
                    throw IllegalArgumentException("URI cannot be empty")
                }
                val resolver: ContentResolver = context.contentResolver
                try {
                    resolver.openInputStream(uri)?.use { inputStream ->
                        val mimeType = resolver.getType(uri)?.lowercase()
                        val ext = uri.lastPathSegment
                            ?.substringAfterLast('.', "")
                            ?.lowercase()
                            .orEmpty()
                        val isImage = mimeType?.startsWith("image/") == true ||
                            SUPPORTED_IMAGE_EXTENSIONS.contains(ext)
                        if (!isImage) {
                            throw IllegalArgumentException("Unsupported file type: $mimeType")
                        }

                        val tempFile = tempFileManager.createTempFile(
                            prefix = "import_image_",
                            suffix = ".${getExtensionFromImageMime(mimeType, ext)}",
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
                        MediaError.VideoError.InvalidFormat(uri.toString(), "image/*")
                    is IllegalStateException ->
                        MediaError.FileError.ReadFailed(uri.toString(), error)
                    is SecurityException ->
                        MediaError.FileError.PermissionDenied(uri.toString(), "READ")
                    else -> MediaError.FileError.ReadFailed(uri.toString(), error)
                }
            }
        }
    }

    override suspend fun getImageInfo(filePath: String): Result<VideoFileInfo> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(filePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    throw IllegalArgumentException("Not a decodable image: $filePath")
                }
                val file = File(filePath)
                VideoFileInfo(
                    path = filePath,
                    name = file.nameWithoutExtension.ifBlank { "image" },
                    durationMs = 0L, // a still image has no intrinsic duration
                    width = bounds.outWidth,
                    height = bounds.outHeight,
                    fps = 0f,
                    rotation = exifRotationOf(filePath),
                    hasAudio = false,
                    sizeBytes = if (file.exists()) file.length() else 0L,
                    mimeType = "image/*",
                )
            }.mapError { error ->
                MediaError.VideoError.DecodingFailed(filePath, error)
            }
        }
    }

    override suspend fun extractImageFrame(
        filePath: String,
        maxWidth: Int,
    ): Result<Bitmap> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(filePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    throw IllegalStateException("Not a decodable image: $filePath")
                }
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= maxWidth &&
                    bounds.outHeight / (sample * 2) >= 1
                ) {
                    sample *= 2
                }
                val decoded = BitmapFactory.decodeFile(
                    filePath,
                    BitmapFactory.Options().apply { inSampleSize = sample },
                ) ?: throw IllegalStateException("Cannot decode image: $filePath")
                val rotated = applyExifRotation(decoded, filePath)
                scaleToWidth(rotated, maxWidth)
            }.mapError { error ->
                MediaError.VideoError.ThumbnailFailed(filePath, error)
            }
        }
    }

    /** Reads the EXIF orientation of a JPEG and maps it to clockwise degrees. */
    private fun exifRotationOf(path: String): Int {
        return try {
            val exif = android.media.ExifInterface(path)
            when (exif.getAttributeInt(
                android.media.ExifInterface.TAG_ORIENTATION,
                android.media.ExifInterface.ORIENTATION_NORMAL,
            )) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } catch (e: Exception) {
            0
        }
    }

    /** Returns [bmp] rotated according to its EXIF orientation (no-op otherwise). */
    private fun applyExifRotation(bmp: Bitmap, path: String): Bitmap {
        val degrees = exifRotationOf(path)
        if (degrees == 0) return bmp
        return try {
            val matrix = android.graphics.Matrix().apply { postRotate(degrees.toFloat()) }
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
            if (rotated !== bmp) bmp.recycle()
            rotated
        } catch (e: Exception) {
            bmp
        }
    }

    private fun getExtensionFromImageMime(mimeType: String?, ext: String): String {
        return when (mimeType) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> if (SUPPORTED_IMAGE_EXTENSIONS.contains(ext)) ext else "jpg"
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
