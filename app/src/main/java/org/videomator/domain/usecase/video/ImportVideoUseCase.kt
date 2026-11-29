package org.videomator.domain.usecase.video

import android.content.Context
import android.net.Uri
import org.videomator.domain.model.audio.Project
import org.videomator.domain.model.result.MediaError
import org.videomator.domain.model.result.Result
import org.videomator.domain.model.video.VideoClip
import org.videomator.domain.model.video.VideoTrack
import org.videomator.domain.repository.ProjectRepository
import org.videomator.domain.repository.VideoRepository
import java.io.File
import java.util.UUID

/**
 * Use case for importing video files into a project.
 *
 * Mirrors [org.videomator.domain.usecase.project.ImportAudioUseCase] for the
 * video side: the picked file is copied to durable app storage (so saved
 * projects keep working after restarts), probed with the platform APIs and
 * added to a video track as a non-destructive [VideoClip].
 *
 * @property videoRepository Repository for video file operations
 * @property projectRepository Repository for project operations
 */
class ImportVideoUseCase(
    private val videoRepository: VideoRepository,
    private val projectRepository: ProjectRepository,
) {

    /**
     * Queries the original display name of the picked file.
     */
    private fun getDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && cursor.moveToFirst()) cursor.getString(nameIndex) else null
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Copies an imported video file into durable app storage so that saved
     * projects keep working after app restarts (temp dirs are not guaranteed).
     */
    private fun moveToDurableStorage(context: Context, tempPath: String, displayName: String?): String {
        val importsDir = File(context.filesDir, "imports").apply { mkdirs() }
        val source = File(tempPath)
        val safeName = displayName
            ?.replace(Regex("[^a-zA-Z0-9 ._-]"), "_")
            ?.takeLast(80)
            ?.ifBlank { null }
            ?: source.name
        val target = File(importsDir, "${UUID.randomUUID()}_$safeName")
        // Atomic copy (see ImportAudioUseCase): no truncated files on crash
        val tmp = File(importsDir, "${target.name}.tmp")
        try {
            source.copyTo(tmp, overwrite = true)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            source.delete()
        } catch (e: Exception) {
            tmp.delete()
            if (target.exists()) target.delete()
            throw e
        }
        return target.absolutePath
    }

    /**
     * The user-visible clip name for a durable file name.
     */
    private fun clipNameFor(filePath: String): String {
        val fileName = File(filePath).name
        // Strip the durable-storage uuid prefix (up to the first '_')
        return fileName.substringAfter('_', fileName).substringBeforeLast('.', fileName)
    }

    /**
     * Imports a video file into the project.
     *
     * @param project Current project
     * @param trackId ID of the video track to import into (null for the base track)
     * @param uri URI of the video file
     * @param context Android context
     * @return Result containing the updated project
     */
    suspend fun importVideo(
        project: Project,
        trackId: Int?,
        uri: Uri,
        context: Context,
    ): Result<Project> {
        return try {
            // Import the video file
            val importResult = videoRepository.importVideo(context, uri)
            if (importResult.isError) {
                return importResult.map { project }
            }

            // Move to durable storage so the clip survives app restarts,
            // preserving the original file name
            val displayName = getDisplayName(context, uri)
            val filePath = moveToDurableStorage(context, importResult.getOrThrow(), displayName)

            // Probe the video file
            val infoResult = videoRepository.getVideoInfo(filePath)
            if (infoResult.isError) {
                return infoResult.map { project }
            }
            val videoInfo = infoResult.getOrThrow()

            // Determine which video track to use: the requested one, else the
            // base track, else a new base track (created on the first video
            // import — unified projects hold audio and video together)
            var targetProject = project
            val targetTrack = if (trackId != null) {
                targetProject.findVideoTrack(trackId)
            } else {
                targetProject.baseVideoTrack
            }
            val track = targetTrack ?: run {
                val newTrack = VideoTrack(
                    id = targetProject.videoTracks.size + 1,
                    name = "Layer ${targetProject.videoTracks.size + 1}",
                    isOverlay = targetProject.videoTracks.isNotEmpty(),
                )
                // Keep the project WITH the new track, otherwise the clip
                // below would be added to a track the project does not have.
                targetProject = targetProject.addVideoTrack(newTrack)
                newTrack
            }

            // Create a new clip
            val clip = VideoClip(
                id = UUID.randomUUID().toString(),
                uri = filePath,
                name = clipNameFor(filePath),
                offsetMs = 0L,
                durationMs = videoInfo.durationMs,
                endTrimMs = videoInfo.durationMs,
                sourceWidth = videoInfo.width,
                sourceHeight = videoInfo.height,
                sourceRotation = videoInfo.rotation,
                hasAudio = videoInfo.hasAudio,
            )

            // Add clip to track
            val updatedProject = targetProject.updateVideoTrack(track.id) { t ->
                t.copy(clips = t.clips.toMutableList().apply { add(clip) })
            }

            Result.success(updatedProject)
        } catch (e: Exception) {
            Result.fromException(e)
        }
    }

    /**
     * Imports a still image (jpg/png/webp) as a PiP overlay clip: the image is
     * shown on top of the base video for [durationMs] (default
     * [VideoClip.DEFAULT_IMAGE_DURATION_MS]) at the clip's timeline position.
     *
     * The image is copied to durable storage like videos and probed with
     * BitmapFactory (+ EXIF rotation). The clip gets [VideoClip.isImage] =
     * true and no audio. The target track is the requested one when it is an
     * overlay (PiP) track, else the first overlay track, else a new track.
     *
     * @param project Current project
     * @param trackId ID of the video track to import into (null = first overlay track)
     * @param uri URI of the image file
     * @param context Android context
     * @param durationMs How long the image stays on the timeline
     * @return Result containing the updated project
     */
    suspend fun importImage(
        project: Project,
        trackId: Int?,
        uri: Uri,
        context: Context,
        durationMs: Long = VideoClip.DEFAULT_IMAGE_DURATION_MS,
    ): Result<Project> {
        return try {
            val importResult = videoRepository.importImage(context, uri)
            if (importResult.isError) {
                return importResult.map { project }
            }

            val displayName = getDisplayName(context, uri)
            val filePath = moveToDurableStorage(context, importResult.getOrThrow(), displayName)

            val infoResult = videoRepository.getImageInfo(filePath)
            if (infoResult.isError) {
                return infoResult.map { project }
            }
            val imageInfo = infoResult.getOrThrow()

            var targetProject = project
            val targetTrack = if (trackId != null) {
                targetProject.findVideoTrack(trackId)
            } else {
                targetProject.overlayVideoTracks.firstOrNull()
                    ?: targetProject.baseVideoTrack
            }
            val track = targetTrack ?: run {
                val newTrack = VideoTrack(
                    id = targetProject.videoTracks.size + 1,
                    name = "Layer ${targetProject.videoTracks.size + 1}",
                    isOverlay = targetProject.videoTracks.isNotEmpty(),
                )
                targetProject = targetProject.addVideoTrack(newTrack)
                newTrack
            }

            val duration = durationMs.coerceAtLeast(VideoClip.MIN_VISIBLE_MS)
            val clip = VideoClip(
                id = UUID.randomUUID().toString(),
                uri = filePath,
                name = clipNameFor(filePath),
                offsetMs = 0L,
                durationMs = duration,
                endTrimMs = duration,
                sourceWidth = imageInfo.width,
                sourceHeight = imageInfo.height,
                sourceRotation = imageInfo.rotation,
                hasAudio = false,
                isImage = true,
            )

            val updatedProject = targetProject.updateVideoTrack(track.id) { t ->
                t.copy(clips = t.clips.toMutableList().apply { add(clip) })
            }

            Result.success(updatedProject)
        } catch (e: Exception) {
            Result.fromException(e)
        }
    }
}
