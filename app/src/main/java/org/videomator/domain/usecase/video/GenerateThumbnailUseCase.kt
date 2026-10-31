package org.videomator.domain.usecase.video

import android.graphics.Bitmap
import org.videomator.domain.model.result.Result
import org.videomator.domain.model.video.VideoClip
import org.videomator.domain.repository.VideoRepository
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Use case for generating video thumbnails.
 *
 * Thumbnails are extracted with the platform APIs ([VideoRepository]) and
 * can be persisted as PNG files for the timeline clip blocks.
 *
 * @property videoRepository Repository for video file operations
 */
class GenerateThumbnailUseCase(
    private val videoRepository: VideoRepository,
) {

    /**
     * Extracts a frame of the clip's source at the given source time.
     *
     * @param clip Clip whose source is sampled
     * @param sourceTimeMs Time inside the source file, in milliseconds
     * @param maxWidth Maximum width of the returned bitmap
     * @return Result containing the frame bitmap
     */
    suspend fun generateThumbnail(
        clip: VideoClip,
        sourceTimeMs: Long,
        maxWidth: Int = 320,
    ): Result<Bitmap> {
        return videoRepository.extractFrame(clip.uri, sourceTimeMs, maxWidth)
    }

    /**
     * Generates a thumbnail and persists it as a PNG file.
     *
     * @param clip Clip whose source is sampled
     * @param sourceTimeMs Time inside the source file, in milliseconds
     * @param cacheDir Directory where the PNG is written
     * @param maxWidth Maximum width of the bitmap
     * @return Result containing the path of the written PNG
     */
    suspend fun generateThumbnailFile(
        clip: VideoClip,
        sourceTimeMs: Long,
        cacheDir: File,
        maxWidth: Int = 320,
    ): Result<String> {
        return try {
            val frame = videoRepository.extractFrame(clip.uri, sourceTimeMs, maxWidth)
            if (frame.isError) {
                return frame.map { "" }
            }
            cacheDir.mkdirs()
            val out = File(cacheDir, "thumb_${UUID.randomUUID()}.png")
            FileOutputStream(out).use { os ->
                frame.getOrThrow().compress(Bitmap.CompressFormat.PNG, 100, os)
            }
            Result.success(out.absolutePath)
        } catch (e: Exception) {
            Result.fromException(e)
        }
    }
}
