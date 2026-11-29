package org.videomator.domain.usecase.project

import android.content.Context
import android.net.Uri
import org.videomator.domain.model.audio.Project
import org.videomator.domain.model.audio.Track
import org.videomator.domain.model.audio.TrackClip
import org.videomator.domain.model.result.MediaError
import org.videomator.domain.model.result.Result
import org.videomator.domain.repository.AudioRepository
import org.videomator.domain.repository.ProjectRepository
import java.io.File
import java.util.UUID

/**
 * Use case for importing audio files into a project.
 *
 * This use case handles:
 * - Validating imported audio files
 * - Creating clips from imported files
 * - Adding clips to tracks
 * - Updating the project state
 *
 * @property audioRepository Repository for audio operations
 * @property projectRepository Repository for project operations
 */
class ImportAudioUseCase(
    private val audioRepository: AudioRepository,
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
     * Copies an imported audio file into durable app storage so that saved
     * projects keep working after app restarts (temp dirs are not guaranteed).
     *
     * @param context Android context
     * @param tempPath Path of the temporary imported file
     * @param displayName Original file name, used for the durable copy
     * @return Path of the durable copy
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
        // Atomic copy: a crash mid-copy must not leave a truncated file that a
        // clip would then point to (the clip would fail to decode later).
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
     * Imports an audio file into the project.
     *
     * @param project Current project
     * @param trackId ID of the track to import into (null for default track)
     * @param uri URI of the audio file
     * @param context Android context
     * @param startTrimMs Start of the imported range within the source (0 = from the beginning)
     * @param endTrimMs End of the imported range within the source (null = to the end)
     * @return Result containing the updated project
     */
    suspend fun importAudio(
        project: Project,
        trackId: Int?,
        uri: Uri,
        context: Context,
        startTrimMs: Long = 0L,
        endTrimMs: Long? = null,
    ): Result<Project> {
        return try {
            // Import the audio file
            val importResult = audioRepository.importAudio(context, uri)

            if (importResult.isError) {
                return importResult.map { project }
            }

            val tempFilePath = importResult.getOrThrow()

            // Move to durable storage so the clip survives app restarts,
            // preserving the original file name
            val displayName = getDisplayName(context, uri)
            val filePath = moveToDurableStorage(context, tempFilePath, displayName)

            // Get file info
            val infoResult = audioRepository.getAudioInfo(filePath)

            if (infoResult.isError) {
                return infoResult.map { project }
            }

            val audioInfo = infoResult.getOrThrow()

            // Determine which track to use: the requested one, else the first
            // one, else a new track (kept in the project, otherwise the clip
            // below would be added to a track the project does not have)
            var targetProject = project
            val targetTrack = if (trackId != null) {
                targetProject.findTrack(trackId)
                    ?: return Result.error(MediaError.TrackError.NotFound(trackId))
            } else {
                targetProject.tracks.firstOrNull() ?: run {
                    val newTrack = Track(
                        id = targetProject.tracks.size + 1,
                        name = "Layer ${targetProject.tracks.size + 1}",
                    )
                    targetProject = targetProject.addTrack(newTrack)
                    newTrack
                }
            }

            // Create a new clip; the imported range is stored as trims, so
            // the source file itself is never modified (non-destructive)
            val duration = audioInfo.durationMs.coerceAtLeast(0L)
            val start = startTrimMs.coerceIn(0L, duration)
            val end = (endTrimMs ?: duration).coerceIn(start, duration)
            val clip = TrackClip(
                id = UUID.randomUUID().toString(),
                uri = filePath,
                name = clipNameFor(filePath),
                offsetMs = 0L,
                durationMs = duration,
                startTrimMs = start,
                endTrimMs = end,
            )

            // Add clip to track
            val updatedProject = targetProject.updateTrack(targetTrack.id) { t ->
                t.copy(clips = t.clips.toMutableList().apply { add(clip) })
            }

            Result.success(updatedProject)
            
        } catch (e: Exception) {
            Result.fromException(e)
        }
    }
    
    
    
    
}
