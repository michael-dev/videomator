package org.videomator.domain.repository

import android.content.Context
import android.net.Uri
import org.videomator.domain.model.result.MediaError
import org.videomator.domain.model.result.Result
import java.io.File

/**
 * Repository interface for audio file operations.
 *
 * This interface defines the contract for importing, exporting, and managing audio files.
 * Implementations can use different strategies (file system, content resolver, etc.).
 */
interface AudioRepository {
    
    /**
     * Imports an audio file from a URI.
     *
     * @param context Android context for file access
     * @param uri URI of the audio file
     * @return Result containing the path to the imported file
     */
    suspend fun importAudio(context: Context, uri: Uri): Result<String>
    
    /**
     * Imports multiple audio files.
     *
     * @param context Android context
     * @param uris List of URIs to import
     * @return Result containing list of imported file paths
     */
    suspend fun importMultipleAudio(context: Context, uris: List<Uri>): Result<List<String>>
    
    /**
     * Extracts the audio track of a video file into a WAV file.
     *
     * @param context Android context
     * @param videoUri URI of the video file
     * @param outputPath Path for the extracted audio file
     * @return Result containing the output path
     */
    suspend fun extractAudioFromVideo(
        context: Context,
        videoUri: Uri,
        outputPath: String,
    ): Result<String>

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
     * Validates if a file is a supported audio format.
     *
     * @param filePath Path to the file
     * @return Result containing validation result
     */
    suspend fun validateAudioFile(filePath: String): Result<Boolean>
    
    /**
     * Validates if a URI points to a supported audio format.
     *
     * @param context Android context
     * @param uri URI to validate
     * @return Result containing validation result
     */
    suspend fun validateAudioUri(context: Context, uri: Uri): Result<Boolean>
    
    /**
     * Deletes a temporary audio file.
     *
     * @param filePath Path to the file to delete
     * @return Result indicating success or failure
     */
    suspend fun deleteFile(filePath: String): Result<Boolean>
    
    /**
     * Cleans up all temporary files.
     *
     * @return Result indicating success or failure
     */
    suspend fun cleanupTempFiles(): Result<Int>
    
    /**
     * Gets the list of supported audio file formats.
     */
    fun getSupportedFormats(): List<AudioFormat>
    
    /**
     * Checks if a format is supported.
     *
     * @param format Format to check
     * @return true if supported, false otherwise
     */
    fun isFormatSupported(format: String): Boolean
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
        /** Common audio formats */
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
        
        /**
         * Gets a format by its extension.
         */
        fun byExtension(extension: String): AudioFormat? {
            return ALL.find { it.extension.equals(extension, ignoreCase = true) }
        }
        
        /**
         * Checks if an extension is supported.
         */
        fun isSupported(extension: String): Boolean {
            return byExtension(extension) != null
        }
        
        /**
         * Gets the default extension for a MIME type.
         */
        fun defaultExtensionForMimeType(mimeType: String): String? {
            return ALL.find { it.mimeType.equals(mimeType, ignoreCase = true) }?.extension
        }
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
     * Loads a project by its ID.
     *
     * @param projectId The ID of the project to load
     * @return Result containing the loaded project, or an error
     */
    suspend fun loadProjectById(projectId: String): Result<org.videomator.domain.model.audio.Project> {
        return loadProject(projectId)
    }
    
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
    
    /**
     * Gets the temporary files directory.
     */
    fun getTempDirectory(context: Context): File
}
