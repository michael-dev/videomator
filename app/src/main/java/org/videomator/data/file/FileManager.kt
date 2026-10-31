package org.videomator.data.file

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import org.videomator.domain.model.result.MediaError
import org.videomator.domain.model.result.Result
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * Manager for file operations in Videomator.
 *
 * Handles file I/O operations including reading, writing, copying, and moving files.
 * Provides utility methods for working with files on Android.
 *
 * @property context Android context
 */
class FileManager(
    private val context: Context,
) {
    
    companion object {
        private const val TAG = "FileManager"
        
        /** Default buffer size for file operations */
        private const val BUFFER_SIZE = 8192
        
        /** Maximum file size for in-memory operations (10MB) */
        private const val MAX_MEMORY_FILE_SIZE = 10 * 1024 * 1024L
        
        /** Default audio directory name */
        private const val AUDIO_DIR_NAME = "Videomator"
        
        /** Default projects directory name */
        private const val PROJECTS_DIR_NAME = "Projects"
        
        /** Default exports directory name */
        private const val EXPORTS_DIR_NAME = "Exports"
    }
    
    /**
     * Gets the application's external files directory.
     */
    fun getExternalFilesDir(): File {
        return context.getExternalFilesDir(null) ?: context.filesDir
    }
    
    /**
     * Gets the application's cache directory.
     */
    fun getCacheDir(): File {
        return context.cacheDir
    }
    
    /**
     * Gets the audio directory for storing audio files.
     */
    fun getAudioDir(): File {
        val dir = File(getExternalFilesDir(), AUDIO_DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }
    
    /**
     * Gets the projects directory.
     */
    fun getProjectsDir(): File {
        val dir = File(getAudioDir(), PROJECTS_DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }
    
    /**
     * Gets the exports directory.
     */
    fun getExportsDir(): File {
        val dir = File(getAudioDir(), EXPORTS_DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }
    
    /**
     * Gets the public documents directory for saving files.
     */
    fun getPublicDocumentsDir(): File? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.getExternalMediaDirs().firstOrNull()
        } else {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        }
    }
    
    /**
     * Gets the public music directory for saving audio files.
     */
    fun getPublicMusicDir(): File? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            File(getPublicDocumentsDir(), "Music").apply {
                if (!exists()) mkdirs()
            }
        } else {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        }
    }
    
    /**
     * Checks if external storage is available.
     */
    fun isExternalStorageAvailable(): Boolean {
        return Environment.getExternalStorageState() == Environment.MEDIA_MOUNTED
    }
    
    /**
     * Checks if a file exists.
     */
    fun exists(filePath: String): Boolean {
        return File(filePath).exists()
    }
    
    /**
     * Checks if a file exists and is readable.
     */
    fun canRead(filePath: String): Boolean {
        val file = File(filePath)
        return file.exists() && file.canRead()
    }
    
    /**
     * Checks if a file exists and is writable.
     */
    fun canWrite(filePath: String): Boolean {
        val file = File(filePath)
        return file.exists() && file.canWrite()
    }
    
    /**
     * Creates a new directory.
     */
    fun createDirectory(path: String): Boolean {
        return File(path).mkdirs()
    }
    
    /**
     * Creates a new file.
     */
    fun createFile(path: String): Boolean {
        val file = File(path)
        if (file.parentFile?.exists() != true) {
            file.parentFile?.mkdirs()
        }
        return file.createNewFile()
    }
    
    /**
     * Copies a file from one location to another.
     */
    fun copyFile(srcPath: String, dstPath: String): Result<Long> {
        return try {
            val srcFile = File(srcPath)
            val dstFile = File(dstPath)
            
            if (!srcFile.exists()) {
                return Result.error(
                    org.videomator.domain.model.result.MediaError.FileError.NotFound(srcPath)
                )
            }
            
            if (dstFile.parentFile?.exists() != true) {
                dstFile.parentFile?.mkdirs()
            }
            
            val bytesCopied = srcFile.inputStream().use { input ->
                dstFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            Result.success(bytesCopied)
            
        } catch (e: Exception) {
            Result.error(
                org.videomator.domain.model.result.MediaError.FileError.WriteFailed(dstPath, e)
            )
        }
    }
    
    /**
     * Copies a file from a URI to a destination path.
     */
    suspend fun copyFromUri(
        context: Context,
        uri: Uri,
        dstPath: String,
    ): Result<Long> {
        return try {
            val resolver: ContentResolver = context.contentResolver
            val inputStream: InputStream? = resolver.openInputStream(uri)
            
            if (inputStream == null) {
                return Result.error(
                    org.videomator.domain.model.result.MediaError.FileError.PermissionDenied(
                        uri.toString(),
                        "READ"
                    )
                )
            }
            
            val dstFile = File(dstPath)
            if (dstFile.parentFile?.exists() != true) {
                dstFile.parentFile?.mkdirs()
            }
            
            val outputStream = FileOutputStream(dstFile)
            val buffer = ByteArray(BUFFER_SIZE)
            var bytesCopied: Long = 0
            var bytesRead: Int
            
            try {
                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    outputStream.write(buffer, 0, bytesRead)
                    bytesCopied += bytesRead
                }
                Result.success(bytesCopied)
            } finally {
                inputStream.close()
                outputStream.close()
            }
            
        } catch (e: SecurityException) {
            Result.error(
                org.videomator.domain.model.result.MediaError.FileError.PermissionDenied(
                    uri.toString(),
                    "READ"
                )
            )
        } catch (e: Exception) {
            Result.error(
                org.videomator.domain.model.result.MediaError.FileError.WriteFailed(dstPath, e)
            )
        }
    }
    
    /**
     * Copies a file to the cache directory.
     */
    suspend fun copyToCache(
        context: Context,
        uri: Uri,
    ): Result<String> {
        return try {
            val resolver: ContentResolver = context.contentResolver
            val inputStream: InputStream? = resolver.openInputStream(uri)
            
            if (inputStream == null) {
                return Result.error(
                    org.videomator.domain.model.result.MediaError.FileError.PermissionDenied(
                        uri.toString(),
                        "READ"
                    )
                )
            }
            
            // Get file name from URI
            val fileName = getFileNameFromUri(context, uri) ?: "${UUID.randomUUID()}"
            
            // Create output file
            val outputFile = File.createTempFile(
                fileName,
                ".tmp",
                context.cacheDir
            )
            
            // Copy data
            val outputStream = FileOutputStream(outputFile)
            val buffer = ByteArray(BUFFER_SIZE)
            var bytesRead: Int
            
            try {
                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    outputStream.write(buffer, 0, bytesRead)
                }
                Result.success(outputFile.absolutePath)
            } finally {
                inputStream.close()
                outputStream.close()
            }
            
        } catch (e: SecurityException) {
            Result.error(
                org.videomator.domain.model.result.MediaError.FileError.PermissionDenied(
                    uri.toString(),
                    "READ"
                )
            )
        } catch (e: Exception) {
            Result.error(
                org.videomator.domain.model.result.MediaError.FileError.WriteFailed("", e)
            )
        }
    }
    
    /**
     * Moves a file from one location to another.
     */
    fun moveFile(srcPath: String, dstPath: String): Result<Boolean> {
        return try {
            val srcFile = File(srcPath)
            val dstFile = File(dstPath)
            
            if (!srcFile.exists()) {
                return Result.error(
                    org.videomator.domain.model.result.MediaError.FileError.NotFound(srcPath)
                )
            }
            
            if (dstFile.parentFile?.exists() != true) {
                dstFile.parentFile?.mkdirs()
            }
            
            val moved = srcFile.renameTo(dstFile)
            Result.success(moved)
            
        } catch (e: Exception) {
            Result.error(
                org.videomator.domain.model.result.MediaError.FileError.WriteFailed(dstPath, e)
            )
        }
    }
    
    /**
     * Deletes a file.
     */
    fun deleteFile(filePath: String): Result<Boolean> {
        return try {
            val file = File(filePath)
            if (!file.exists()) {
                return Result.error(
                    org.videomator.domain.model.result.MediaError.FileError.NotFound(filePath)
                )
            }
            
            val deleted = file.delete()
            Result.success(deleted)
            
        } catch (e: Exception) {
            Result.error(
                org.videomator.domain.model.result.MediaError.FileError.WriteFailed(filePath, e)
            )
        }
    }
    
    /**
     * Reads the content of a file as bytes.
     */
    fun readFileBytes(filePath: String): Result<ByteArray> {
        return try {
            val file = File(filePath)
            if (!file.exists()) {
                return Result.error(
                    org.videomator.domain.model.result.MediaError.FileError.NotFound(filePath)
                )
            }
            
            if (file.length() > MAX_MEMORY_FILE_SIZE) {
                throw OutOfMemoryError("File is too large to read into memory")
            }
            
            Result.success(file.readBytes())
            
        } catch (e: OutOfMemoryError) {
            Result.error(
                org.videomator.domain.model.result.MediaError.ProcessingError.InvalidParameters(
                    "File too large"
                )
            )
        } catch (e: Exception) {
            Result.error(
                org.videomator.domain.model.result.MediaError.FileError.ReadFailed(filePath, e)
            )
        }
    }
    
    /**
     * Writes bytes to a file.
     */
    fun writeFileBytes(filePath: String, bytes: ByteArray): Result<Long> {
        return try {
            val file = File(filePath)
            if (file.parentFile?.exists() != true) {
                file.parentFile?.mkdirs()
            }
            
            file.writeBytes(bytes)
            Result.success(bytes.size.toLong())
            
        } catch (e: Exception) {
            Result.error(
                org.videomator.domain.model.result.MediaError.FileError.WriteFailed(filePath, e)
            )
        }
    }
    
    /**
     * Gets the size of a file in bytes.
     */
    fun getFileSize(filePath: String): Result<Long> {
        return try {
            val file = File(filePath)
            if (!file.exists()) {
                return Result.error(
                    org.videomator.domain.model.result.MediaError.FileError.NotFound(filePath)
                )
            }
            
            Result.success(file.length())
            
        } catch (e: Exception) {
            Result.error(
                org.videomator.domain.model.result.MediaError.FileError.ReadFailed(filePath, e)
            )
        }
    }
    
    /**
     * Gets the last modified time of a file.
     */
    fun getLastModified(filePath: String): Result<Long> {
        return try {
            val file = File(filePath)
            if (!file.exists()) {
                return Result.error(
                    org.videomator.domain.model.result.MediaError.FileError.NotFound(filePath)
                )
            }
            
            Result.success(file.lastModified())
            
        } catch (e: Exception) {
            Result.error(
                org.videomator.domain.model.result.MediaError.FileError.ReadFailed(filePath, e)
            )
        }
    }
    
    /**
     * Gets the file name from a URI.
     */
    fun getFileNameFromUri(context: Context, uri: Uri): String? {
        return try {
            val resolver: ContentResolver = context.contentResolver
            val cursor = resolver.query(uri, null, null, null, null)
            cursor?.use {
                val nameIndex = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (it.moveToFirst() && nameIndex != -1) {
                    it.getString(nameIndex)
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error getting file name from URI", e)
            null
        }
    }
    
    /**
     * Gets the MIME type from a URI.
     */
    fun getMimeTypeFromUri(context: Context, uri: Uri): String? {
        return try {
            val resolver: ContentResolver = context.contentResolver
            resolver.getType(uri)
        } catch (e: Exception) {
            Log.e(TAG, "Error getting MIME type from URI", e)
            null
        }
    }
    
    /**
     * Gets the file extension from a URI.
     */
    fun getExtensionFromUri(context: Context, uri: Uri): String? {
        return getFileNameFromUri(context, uri)?.substringAfterLast('.', "")
    }
    
    /**
     * Saves a file to the public storage.
     *
     * @param filePath Source file path
     * @param destinationName Destination file name
     * @param mimeType MIME type of the file
     * @return Result containing the URI of the saved file
     */
    fun saveToPublicStorage(
        filePath: String,
        destinationName: String,
        mimeType: String,
    ): Result<Uri> {
        return try {
            val file = File(filePath)
            if (!file.exists()) {
                return Result.error(
                    org.videomator.domain.model.result.MediaError.FileError.NotFound(filePath)
                )
            }
            
            val resolver: ContentResolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, destinationName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "Music/Videomator")
                }
            }
            
            val uri: Uri? = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            
            if (uri == null) {
                return Result.error(
                    org.videomator.domain.model.result.MediaError.FileError.WriteFailed(
                        "",
                        Exception("Could not create new MediaStore entry")
                    )
                )
            }
            
            resolver.openOutputStream(uri)?.use { outputStream ->
                file.inputStream().use { inputStream ->
                    inputStream.copyTo(outputStream)
                }
            }
            
            Result.success(uri)
            
        } catch (e: SecurityException) {
            Result.error(
                org.videomator.domain.model.result.MediaError.FileError.PermissionDenied(
                    filePath,
                    "WRITE_EXTERNAL_STORAGE"
                )
            )
        } catch (e: Exception) {
            Result.error(
                org.videomator.domain.model.result.MediaError.FileError.WriteFailed(filePath, e)
            )
        }
    }
    
    /**
     * Creates a unique file name.
     */
    fun createUniqueFileName(
        directory: File,
        baseName: String,
        extension: String,
    ): String {
        var file = File(directory, "$baseName.$extension")
        var counter = 1
        
        while (file.exists()) {
            file = File(directory, "${baseName}_$counter.$extension")
            counter++
        }
        
        return file.name
    }
    
    /**
     * Creates a unique file in a directory.
     */
    fun createUniqueFile(
        directory: File,
        baseName: String,
        extension: String,
    ): File {
        val fileName = createUniqueFileName(directory, baseName, extension)
        return File(directory, fileName)
    }
    
    /**
     * Lists all files in a directory.
     */
    fun listFiles(directory: File): List<File> {
        return directory.listFiles()?.toList() ?: emptyList()
    }
    
    /**
     * Lists all files in a directory matching a filter.
     */
    fun listFiles(directory: File, filter: (File) -> Boolean): List<File> {
        return directory.listFiles()?.filter(filter) ?: emptyList()
    }
    
    /**
     * Gets the file extension from a file path.
     */
    fun getExtension(filePath: String): String {
        return File(filePath).extension
    }
    
    /**
     * Gets the file name without extension from a file path.
     */
    fun getNameWithoutExtension(filePath: String): String {
        val file = File(filePath)
        val name = file.name
        val extension = file.extension
        return if (extension.isEmpty()) name else name.substring(0, name.length - extension.length - 1)
    }
    
    /**
     * Changes the extension of a file path.
     */
    fun changeExtension(filePath: String, newExtension: String): String {
        val file = File(filePath)
        return "${file.parent}/${getNameWithoutExtension(filePath)}.$newExtension"
    }
    
    /**
     * Gets the parent directory of a file path.
     */
    fun getParentDirectory(filePath: String): File? {
        return File(filePath).parentFile
    }
    
    /**
     * Checks if a path is a directory.
     */
    fun isDirectory(path: String): Boolean {
        return File(path).isDirectory
    }
    
    /**
     * Checks if a path is a file.
     */
    fun isFile(path: String): Boolean {
        return File(path).isFile
    }
    
    /**
     * Gets the absolute path of a file.
     */
    fun getAbsolutePath(filePath: String): String {
        return File(filePath).absolutePath
    }
    
    /**
     * Gets the canonical path of a file.
     */
    fun getCanonicalPath(filePath: String): String? {
        return try {
            File(filePath).canonicalPath
        } catch (e: Exception) {
            null
        }
    }
    
    /**
     * Checks if two paths point to the same file.
     */
    fun isSameFile(path1: String, path2: String): Boolean {
        return try {
            File(path1).canonicalFile == File(path2).canonicalFile
        } catch (e: Exception) {
            false
        }
    }
}

/**
 * Factory for creating FileManager instances.
 */
object FileManagerFactory {
    
    /**
     * Creates a FileManager for the given context.
     */
    fun create(context: Context): FileManager {
        return FileManager(context)
    }
}
