package org.videomator.data.file

import android.content.Context
import android.util.Log
import java.io.File
import java.util.UUID

/**
 * Manager for temporary files in Videomator.
 *
 * Handles creation, tracking, and cleanup of temporary files used during
 * audio processing and editing operations.
 *
 * @property context Android context
 * @property tempDir Directory for temporary files
 */
class TempFileManager(
    private val context: Context,
) {
    
    companion object {
        private const val TAG = "TempFileManager"
        
        /** Default temporary directory name */
        private const val TEMP_DIR_NAME = "videomator_temp"
        
        /** Maximum number of temporary files to keep */
        private const val MAX_TEMP_FILES = 100
        
        /** Maximum age of temporary files in milliseconds (1 day) */
        private const val MAX_TEMP_FILE_AGE = 24 * 60 * 60 * 1000L
        
        /** Prefix for processed audio files */
        private const val PROCESSED_PREFIX = "processed_"
        
        /** Prefix for mixed audio files */
        private const val MIXED_PREFIX = "mixed_"
        
        /** Prefix for exported files */
        private const val EXPORTED_PREFIX = "exported_"
        
        /** Prefix for imported files */
        private const val IMPORTED_PREFIX = "imported_"
        
        /** Prefix for waveform cache files */
        private const val WAVEFORM_PREFIX = "waveform_"
    }
    
    /**
     * Directory for temporary files.
     */
    private val tempDir: File by lazy {
        File(context.cacheDir, TEMP_DIR_NAME).apply {
            if (!exists()) {
                mkdirs()
            }
        }
    }
    
    /**
     * List of tracked temporary files.
     */
    private val trackedFiles = mutableListOf<TempFile>()
    
    /**
     * Creates a new temporary file.
     *
     * @param prefix Prefix for the file name
     * @param suffix File extension
     * @return Created file
     */
    fun createTempFile(prefix: String = "", suffix: String = ""): File {
        val file = File.createTempFile(
            "${prefix}${UUID.randomUUID()}",
            suffix,
            tempDir
        )
        
        val tempFile = TempFile(
            path = file.absolutePath,
            prefix = prefix,
            suffix = suffix,
            createdAt = System.currentTimeMillis(),
        )
        
        trackedFiles.add(tempFile)
        
        Log.d(TAG, "Created temp file: ${file.absolutePath}")
        
        return file
    }
    
    /**
     * Creates a temporary file for processed audio.
     */
    fun createProcessedFile(suffix: String = ".wav"): File {
        return createTempFile(PROCESSED_PREFIX, suffix)
    }
    
    /**
     * Creates a temporary file for mixed audio.
     */
    fun createMixedFile(suffix: String = ".wav"): File {
        return createTempFile(MIXED_PREFIX, suffix)
    }
    
    /**
     * Creates a temporary file for exported audio.
     */
    fun createExportedFile(suffix: String = ".wav"): File {
        return createTempFile(EXPORTED_PREFIX, suffix)
    }
    
    /**
     * Creates a temporary file for imported audio.
     */
    fun createImportedFile(originalName: String): File {
        val extension = originalName.substringAfterLast('.', "")
        return createTempFile(IMPORTED_PREFIX, ".${extension}")
    }
    
    /**
     * Creates a temporary file for waveform cache.
     */
    fun createWaveformCacheFile(clipId: String, extension: String = ".png"): File {
        return createTempFile("${WAVEFORM_PREFIX}${clipId}_", extension)
    }
    
    /**
     * Gets all temporary files in the temp directory.
     */
    fun getAllTempFiles(): List<File> {
        return tempDir.listFiles()?.toList() ?: emptyList()
    }
    
    /**
     * Cleans up all temporary files.
     *
     * @return Number of files deleted
     */
    fun cleanup(): Int {
        var deletedCount = 0
        
        try {
            // Delete tracked files first
            trackedFiles.forEach { tempFile ->
                try {
                    File(tempFile.path).delete()
                    deletedCount++
                } catch (e: Exception) {
                    Log.e(TAG, "Error deleting tracked temp file: ${tempFile.path}", e)
                }
            }
            
            trackedFiles.clear()
            
            // Delete any remaining files in temp directory
            val files = getAllTempFiles()
            files.forEach { file ->
                try {
                    if (file.exists()) {
                        file.delete()
                        deletedCount++
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error deleting temp file: ${file.absolutePath}", e)
                }
            }
            
            Log.d(TAG, "Cleaned up $deletedCount temporary files")
            
        } catch (e: Exception) {
            Log.e(TAG, "Error during cleanup", e)
        }
        
        return deletedCount
    }
    
    /**
     * Cleans up old temporary files.
     *
     * @return Number of files deleted
     */
    fun cleanupOldFiles(): Int {
        var deletedCount = 0
        val now = System.currentTimeMillis()
        
        try {
            val files = getAllTempFiles()
            files.forEach { file ->
                try {
                    if (file.exists() && now - file.lastModified() > MAX_TEMP_FILE_AGE) {
                        file.delete()
                        deletedCount++
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error deleting old temp file: ${file.absolutePath}", e)
                }
            }
            
            Log.d(TAG, "Cleaned up $deletedCount old temporary files")
            
        } catch (e: Exception) {
            Log.e(TAG, "Error during old files cleanup", e)
        }
        
        return deletedCount
    }
    
    /**
     * Cleans up excess temporary files.
     *
     * @return Number of files deleted
     */
    fun cleanupExcessFiles(): Int {
        var deletedCount = 0
        
        try {
            val files = getAllTempFiles().sortedBy { it.lastModified() }
            
            if (files.size > MAX_TEMP_FILES) {
                val filesToDelete = files.take(files.size - MAX_TEMP_FILES)
                filesToDelete.forEach { file ->
                    try {
                        if (file.exists()) {
                            file.delete()
                            deletedCount++
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Error deleting excess temp file: ${file.absolutePath}", e)
                    }
                }
            }
            
            Log.d(TAG, "Cleaned up $deletedCount excess temporary files")
            
        } catch (e: Exception) {
            Log.e(TAG, "Error during excess files cleanup", e)
        }
        
        return deletedCount
    }
    
    /**
     * Deletes a specific temporary file.
     *
     * @param filePath Path to the file to delete
     * @return true if deleted, false otherwise
     */
    fun deleteTempFile(filePath: String): Boolean {
        return try {
            val file = File(filePath)
            val deleted = file.exists() && file.delete()
            
            if (deleted) {
                trackedFiles.removeIf { it.path == filePath }
                Log.d(TAG, "Deleted temp file: $filePath")
            }
            
            deleted
        } catch (e: Exception) {
            Log.e(TAG, "Error deleting temp file: $filePath", e)
            false
        }
    }
    
    /**
     * Checks if a file is a temporary file.
     */
    fun isTempFile(filePath: String): Boolean {
        return filePath.startsWith(tempDir.absolutePath)
    }
    
    /**
     * Gets the temporary directory.
     */
    fun tempDirectory(): File {
        return tempDir
    }
    
    /**
     * Gets the free space in the temporary directory.
     */
    fun getFreeSpace(): Long {
        return tempDir.freeSpace
    }
    
    /**
     * Gets the total space in the temporary directory.
     */
    fun getTotalSpace(): Long {
        return tempDir.totalSpace
    }
    
    /**
     * Gets the used space in the temporary directory.
     */
    fun getUsedSpace(): Long {
        return getAllTempFiles().sumOf { it.length() }
    }
    
    /**
     * Clears all tracked files without deleting them.
     */
    fun clearTracking() {
        trackedFiles.clear()
    }
    
    /**
     * Gets the number of tracked files.
     */
    fun getTrackedFileCount(): Int {
        return trackedFiles.size
    }
}

/**
 * Represents a tracked temporary file.
 */
data class TempFile(
    val path: String,
    val prefix: String,
    val suffix: String,
    val createdAt: Long,
) {
    val isProcessed: Boolean
        get() = path.contains("processed_")
    
    val isMixed: Boolean
        get() = path.contains("mixed_")
    
    val isExported: Boolean
        get() = path.contains("exported_")
    
    val isImported: Boolean
        get() = path.contains("imported_")
    
    val isWaveform: Boolean
        get() = path.contains("waveform_")
    
    val extension: String
        get() = if (suffix.startsWith(".")) suffix else ".$suffix"
}

/**
 * Factory for creating TempFileManager instances.
 */
object TempFileManagerFactory {
    
    /**
     * Creates a TempFileManager for the given context.
     */
    fun create(context: Context): TempFileManager {
        return TempFileManager(context)
    }
}
