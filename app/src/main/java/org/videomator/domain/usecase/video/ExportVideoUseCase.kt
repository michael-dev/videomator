package org.videomator.domain.usecase.video

import org.videomator.domain.model.audio.Project
import org.videomator.domain.model.result.MediaError
import org.videomator.domain.model.result.Result
import org.videomator.domain.repository.VideoProcessingRepository
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Use case for exporting video projects.
 *
 * The actual rendering (video tracks composited + audio mixed) is delegated
 * to [VideoProcessingRepository]; this use case validates the project and
 * picks a sensible default output path.
 *
 * @property videoProcessingRepository Repository for video rendering
 */
class ExportVideoUseCase(
    private val videoProcessingRepository: VideoProcessingRepository,
) {

    companion object {
        const val DEFAULT_EXPORT_FORMAT = "mp4"
    }

    /**
     * Exports the whole video project to an MP4 file (H.264 + AAC).
     *
     * @param project Project to export (must contain video clips)
     * @param outputPath Destination file path (null for a default temp path)
     * @param onProgress Progress callback (0..1)
     * @return Result containing the exported file path
     */
    suspend fun exportProject(
        project: Project,
        outputPath: String? = null,
        onProgress: (Float) -> Unit = {},
    ): Result<String> {
        return try {
            if (project.allVideoClips.isEmpty()) {
                return Result.error(MediaError.VideoError.NoVideoClips)
            }

            val finalOutputPath = outputPath ?: defaultExportPath(project)
            videoProcessingRepository.renderProjectVideo(project, finalOutputPath, onProgress)
        } catch (e: Exception) {
            Result.fromException(e)
        }
    }

    /**
     * Generates a default export path for a project.
     */
    private fun defaultExportPath(project: Project): String {
        val sanitized = project.name.replace("[^a-zA-Z0-9._-]".toRegex(), "_")
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        return "${sanitized}_$timestamp.$DEFAULT_EXPORT_FORMAT"
    }
}
