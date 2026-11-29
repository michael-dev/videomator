package org.videomator.domain.repository

import android.content.Context
import android.net.Uri
import org.videomator.domain.model.result.Result
import java.io.File

/**
 * Repository interface for audio file operations.
 *
 * This interface defines the contract for importing and probing audio files.
 * Implementations use the Android platform APIs (ContentResolver,
 * MediaMetadataRetriever).
 */
interface AudioRepository {

    /**
     * Imports an audio file from a URI into a durable app-local copy.
     *
     * @param context Android context for file access
     * @param uri URI of the audio file
     * @return Result containing the path to the imported file
     */
    suspend fun importAudio(context: Context, uri: Uri): Result<String>

    /**
     * Gets the duration of an audio file.
     *
     * @param filePath Path to the audio file
     * @return Result containing duration in milliseconds
     */
    suspend fun getAudioDuration(filePath: String): Result<Long>

    /**
     * Gets the duration of an audio file from URI.
     *
     * @param context Android context
     * @param uri URI of the audio file
     * @return Result containing duration in milliseconds
     */
    suspend fun getAudioDuration(context: Context, uri: Uri): Result<Long>

    /**
     * Gets audio file information.
     *
     * @param filePath Path to the audio file
     * @return Result containing audio file info
     */
    suspend fun getAudioInfo(filePath: String): Result<AudioFileInfo>

    /**
     * Decodes an audio URI and downsamples it to [count] normalized peak
     * values (0..1) for drawing a waveform.
     *
     * @param context Android context
     * @param uri URI of the audio file
     * @param count Number of peak buckets
     * @return Result containing the peaks array
     */
    suspend fun getWaveformPeaks(context: Context, uri: Uri, count: Int = 240): Result<FloatArray>
}

/**
 * Information about an audio file.
 */
data class AudioFileInfo(
    val path: String,
    val name: String,
    val durationMs: Long,
    val sampleRate: Int,
    val bitDepth: Int,
    val channels: Int,
    val format: String,
    val sizeBytes: Long,
    val mimeType: String? = null,
) {
    /**
     * Gets the duration in seconds.
     */
    val durationSec: Double
        get() = durationMs / 1000.0

    /**
     * Gets a formatted duration string.
     */
    val formattedDuration: String
        get() {
            val seconds = durationMs / 1000
            val minutes = seconds / 60
            val remainingSeconds = seconds % 60
            return String.format("%d:%02d", minutes, remainingSeconds)
        }

    /**
     * Gets the size in megabytes.
     */
    val sizeMB: Double
        get() = sizeBytes / (1024.0 * 1024.0)

    /**
     * Checks if the audio is stereo.
     */
    val isStereo: Boolean
        get() = channels == 2

    /**
     * Checks if the audio is mono.
     */
    val isMono: Boolean
        get() = channels == 1
}


/**
 * Represents an audio format with its properties.
 */
data class AudioFormat(
    val extension: String,
    val mimeType: String,
    val name: String,
    val isLossless: Boolean = false,
    val isCompressed: Boolean = true,
    val maxBitDepth: Int = 16,
    val maxChannels: Int = 2,
) {
    companion object {
        val MP3 = AudioFormat("mp3", "audio/mpeg", "MP3", isLossless = false, isCompressed = true)
        val WAV = AudioFormat("wav", "audio/wav", "WAV", isLossless = true, isCompressed = false, maxBitDepth = 32, maxChannels = 8)
        val FLAC = AudioFormat("flac", "audio/flac", "FLAC", isLossless = true, isCompressed = true, maxBitDepth = 32)
        val OGG = AudioFormat("ogg", "audio/ogg", "OGG Vorbis", isLossless = false, isCompressed = true)
        val AAC = AudioFormat("aac", "audio/aac", "AAC", isLossless = false, isCompressed = true)
        val M4A = AudioFormat("m4a", "audio/mp4", "M4A", isLossless = false, isCompressed = true)
        val WMA = AudioFormat("wma", "audio/x-ms-wma", "WMA", isLossless = false, isCompressed = true)
        val AIFF = AudioFormat("aiff", "audio/aiff", "AIFF", isLossless = true, isCompressed = false, maxBitDepth = 32)
        val AU = AudioFormat("au", "audio/basic", "AU", isLossless = true, isCompressed = false)
        val CAF = AudioFormat("caf", "audio/x-caf", "CAF", isLossless = true, isCompressed = true)

        /** All supported formats */
        val ALL = listOf(MP3, WAV, FLAC, OGG, AAC, M4A, AIFF, AU)

        /** Lossless formats */
        val LOSSLESS = listOf(WAV, FLAC, AIFF, AU, CAF)

        /** Compressed formats */
        val COMPRESSED = listOf(MP3, OGG, AAC, M4A, WMA)

        /** Gets a format by its extension. */
        fun byExtension(extension: String): AudioFormat? =
            ALL.find { it.extension.equals(extension, ignoreCase = true) }

        /** Checks if an extension is supported. */
        fun isSupported(extension: String): Boolean = byExtension(extension) != null

        /** Gets the default extension for a MIME type. */
        fun defaultExtensionForMimeType(mimeType: String): String? =
            ALL.find { it.mimeType.equals(mimeType, ignoreCase = true) }?.extension
    }
}

/**
 * Repository interface for project management.
 */
interface ProjectRepository {

    /**
     * Saves a project.
     *
     * @param project Project to save
     * @return Result containing the saved project
     */
    suspend fun saveProject(project: org.videomator.domain.model.audio.Project): Result<String>

    /**
     * Loads a project by ID.
     *
     * @param projectId ID of the project to load
     * @return Result containing the loaded project
     */
    suspend fun loadProject(projectId: String): Result<org.videomator.domain.model.audio.Project>

    /**
     * Loads a project from a file.
     *
     * @param filePath Path to the project file
     * @return Result containing the loaded project
     */
    suspend fun loadProjectFromFile(filePath: String): Result<org.videomator.domain.model.audio.Project>

    /**
     * Gets all available projects.
     *
     * @return Result containing list of project info
     */
    suspend fun getAllProjects(): Result<List<org.videomator.domain.model.audio.ProjectInfo>>

    /**
     * Deletes a project by ID.
     *
     * @param projectId ID of the project to delete
     * @return Result indicating success or failure
     */
    suspend fun deleteProject(projectId: String): Result<Boolean>

    /**
     * Creates a new project.
     *
     * @param name Project name
     * @return Result containing the created project
     */
    suspend fun createNewProject(name: String): Result<org.videomator.domain.model.audio.Project>

    /**
     * Saves the current project as a copy with a new name.
     *
     * @param project Current project
     * @param newName New project name
     * @return Result containing the saved copy
     */
    suspend fun saveProjectAs(
        project: org.videomator.domain.model.audio.Project,
        newName: String,
    ): Result<String>

    /**
     * Gets the default projects directory.
     */
    fun getProjectsDirectory(context: Context): File
}
