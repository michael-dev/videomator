package org.videomator.domain.usecase.project

import android.content.Context
import org.videomator.domain.model.audio.Project
import org.videomator.domain.model.audio.Track
import org.videomator.domain.model.audio.TrackClip
import org.videomator.domain.model.result.MediaError
import org.videomator.domain.model.result.Result
import org.videomator.domain.repository.AudioRepository
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Use case for turning a microphone recording (a WAV file produced by
 * MicRecorder) into a timeline clip.
 *
 * The recording file is moved into durable app storage
 * (`filesDir/recordings`) so saved projects keep working after restarts,
 * then a clip is created on the target track (created if the project has no
 * audio track yet).
 */
class RecordAudioUseCase(
    private val audioRepository: AudioRepository,
) {

    /**
     * Adds a recording file as a new clip on [trackId] (or the first track,
     * creating one when the project has none).
     *
     * @param project Current project
     * @param trackId Target audio track (null = default)
     * @param recordingFile WAV file produced by the recorder
     * @param context Android context
     * @return Result containing the updated project
     */
    suspend fun addRecording(
        project: Project,
        trackId: Int?,
        recordingFile: File,
        context: Context,
    ): Result<Project> {
        return try {
            // Durable copy
            val recordingsDir = File(context.filesDir, "recordings").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val durable = File(recordingsDir, "rec_$stamp.wav")
            recordingFile.copyTo(durable, overwrite = true)
            recordingFile.delete()

            // Real duration from the file itself
            val infoResult = audioRepository.getAudioInfo(durable.absolutePath)
            if (infoResult.isError) {
                durable.delete()
                return infoResult.map { project }
            }
            val info = infoResult.getOrThrow()

            val clip = TrackClip(
                id = UUID.randomUUID().toString(),
                uri = durable.absolutePath,
                name = "Recording $stamp",
                offsetMs = 0L,
                durationMs = info.durationMs,
                endTrimMs = info.durationMs,
            )

            var targetProject = project
            val targetTrack = if (trackId != null) {
                targetProject.findTrack(trackId)
                    ?: return Result.error(MediaError.TrackError.NotFound(trackId))
            } else {
                targetProject.tracks.firstOrNull() ?: run {
                    val newTrack = Track(
                        id = targetProject.tracks.size + 1,
                        name = "Track ${targetProject.tracks.size + 1}",
                    )
                    targetProject = targetProject.addTrack(newTrack)
                    newTrack
                }
            }

            val updated = targetProject.updateTrack(targetTrack.id) { t ->
                t.copy(clips = t.clips.toMutableList().apply { add(clip) })
            }
            Result.success(updated)
        } catch (e: Exception) {
            Result.fromException(e)
        }
    }
}
