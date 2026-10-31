package org.videomator.data.repository

import android.content.ContentResolver
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import org.videomator.data.engine.playback.MediaPcmDecoder
import org.videomator.data.engine.playback.WavEncoder
import org.videomator.data.file.TempFileManager
import org.videomator.domain.model.result.MediaError
import org.videomator.domain.model.result.Result
import org.videomator.domain.repository.AudioFileInfo
import org.videomator.domain.repository.AudioFormat
import org.videomator.domain.repository.AudioRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Concrete implementation of AudioRepository.
 *
 * Handles audio file operations including import, export, and file management.
 * Uses the file system and Android ContentResolver for operations.
 *
 * @property context Android context
 * @property tempFileManager Manager for temporary files
 */
class AudioRepositoryImpl(
    private val context: Context,
    private val tempFileManager: TempFileManager,
) : AudioRepository {
    
    companion object {
        private const val TAG = "AudioRepositoryImpl"
        
        /** Supported audio MIME types */
        private val SUPPORTED_MIME_TYPES = setOf(
            "audio/mpeg",
            "audio/wav",
            "audio/wave",
            "audio/x-wav",
            "audio/vnd.wave",
            "audio/flac",
            "audio/x-flac",
            "audio/ogg",
            "application/ogg",
            "audio/aac",
            "audio/mp4",
            "audio/x-ms-wma",
            "audio/aiff",
            "audio/x-aiff",
            "audio/basic",
            "audio/x-caf",
        )
        
        /** Supported audio extensions */
        private val SUPPORTED_EXTENSIONS = setOf(
            "mp3", "wav", "flac", "ogg", "aac", "m4a", "wma", "aiff", "au", "caf"
        )
        
        /** Video MIME types that can contain audio */
        private val VIDEO_MIME_TYPES = setOf(
            "video/mp4",
            "video/webm",
            "video/quicktime",
            "video/x-msvideo",
            "video/3gpp",
            "video/3gpp2",
        )
    }
    
    override fun getSupportedFormats(): List<AudioFormat> {
        return AudioFormat.ALL
    }
    
    override fun isFormatSupported(format: String): Boolean {
        return SUPPORTED_EXTENSIONS.contains(format.lowercase()) ||
               SUPPORTED_MIME_TYPES.contains(format.lowercase())
    }
    
    override suspend fun importAudio(context: Context, uri: Uri): Result<String> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                // Check if URI is valid
                if (uri == Uri.EMPTY) {
                    throw IllegalArgumentException("URI cannot be empty")
                }
                
                // Check if we have permission to read the URI
                val resolver: ContentResolver = context.contentResolver
                
                try {
                    resolver.openInputStream(uri)?.use { inputStream ->
                        // Validate that it's an audio (or video) file. The picker
                        // only offers audio/* and video/*, so accept those
                        // families wholesale: providers report WAV as
                        // "audio/x-wav", FLAC as "audio/x-flac" and OGG as
                        // "application/ogg", and a strict set would reject
                        // perfectly valid files. Decoding is sniffed later by
                        // MediaExtractor, which fails gracefully on bad input.
                        val mimeType = resolver.getType(uri)?.lowercase()

                        if (mimeType != null &&
                            !mimeType.startsWith("audio/") &&
                            !mimeType.startsWith("video/") &&
                            !SUPPORTED_MIME_TYPES.contains(mimeType) &&
                            !VIDEO_MIME_TYPES.contains(mimeType)) {
                            throw IllegalArgumentException(
                                "Unsupported file type: $mimeType"
                            )
                        }
                        
                        // Create a temporary file
                        val tempFile = tempFileManager.createTempFile(
                            prefix = "import_",
                            suffix = ".${getExtensionFromMimeType(mimeType)}",
                        )
                        
                        // Copy the file
                        tempFile.outputStream().use { outputStream ->
                            inputStream.copyTo(outputStream)
                        }
                        
                        tempFile.absolutePath
                    } ?: throw IllegalStateException("Could not open input stream for URI")
                } catch (e: SecurityException) {
                    throw IllegalArgumentException(
                        "Permission denied for URI: $uri",
                        e
                    )
                }
            }.mapError { error ->
                when (error) {
                    is IllegalArgumentException -> MediaError.FileError.InvalidFormat(uri.toString(), "audio/*")
                    is IllegalStateException -> MediaError.FileError.ReadFailed(uri.toString(), error)
                    is SecurityException -> MediaError.FileError.PermissionDenied(uri.toString(), "READ")
                    else -> MediaError.FileError.ReadFailed(uri.toString(), error)
                }
            }
        }
    }
    
    override suspend fun importMultipleAudio(
        context: Context,
        uris: List<Uri>
    ): Result<List<String>> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                uris.map { uri ->
                    importAudio(context, uri).getOrThrow()
                }
            }.mapError { error ->
                when (error) {
                    is MediaError -> error
                    else -> MediaError.FileError.ReadFailed("", error)
                }
            }
        }
    }
    
    override suspend fun extractAudioFromVideo(
        context: Context,
        videoUri: Uri,
        outputPath: String,
    ): Result<String> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                // Validate the MIME type
                val resolver: ContentResolver = context.contentResolver
                val mimeType = resolver.getType(videoUri)?.lowercase()
                if (mimeType == null || !VIDEO_MIME_TYPES.contains(mimeType)) {
                    throw IllegalArgumentException(
                        "URI is not a supported video format: $mimeType"
                    )
                }

                // Copy the video to a local file so the platform decoder can
                // read it (content URIs are not seekable for MediaExtractor)
                val tempVideo = File(context.cacheDir, "extract_${UUID.randomUUID()}.tmp")
                resolver.openInputStream(videoUri)?.use { input ->
                    tempVideo.outputStream().use { output -> input.copyTo(output) }
                }

                // Decode the audio track to PCM and write it as WAV
                val outputFile = File(outputPath)
                outputFile.parentFile?.mkdirs()
                val pcm = MediaPcmDecoder().decodeToStereo44k(tempVideo.absolutePath)
                WavEncoder.write(pcm, outputFile)
                tempVideo.delete()

                outputPath
            }.mapError { error ->
                when (error) {
                    is IllegalArgumentException ->
                        MediaError.FileError.InvalidFormat(videoUri.toString(), "video/*")
                    else -> MediaError.FileError.ReadFailed(videoUri.toString(), error)
                }
            }
        }
    }

    override suspend fun getAudioDuration(filePath: String): Result<Long> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                val file = File(filePath)

                if (!file.exists()) {
                    throw IllegalArgumentException("File not found: $filePath")
                }

                // Read the real duration from the media metadata
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(filePath)
                    val durationMs = retriever
                        .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull()
                    if (durationMs != null && durationMs > 0) {
                        durationMs
                    } else {
                        // Fallback: rough estimate from file size (1MB ≈ 1 minute)
                        val sizeKB = file.length() / 1024
                        (sizeKB * 1000L).coerceAtLeast(1000L)
                    }
                } finally {
                    try {
                        retriever.release()
                    } catch (e: Exception) {
                        // ignore
                    }
                }
            }.mapError { error ->
                MediaError.FileError.ReadFailed(filePath, error)
            }
        }
    }

    override suspend fun getAudioDuration(
        context: Context,
        uri: Uri
    ): Result<Long> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                // Read the real duration from the media metadata
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    val durationMs = retriever
                        .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull()
                    if (durationMs != null && durationMs > 0) {
                        durationMs
                    } else {
                        // Fallback: rough estimate from file size (1MB ≈ 1 minute)
                        val size = getFileSizeFromUri(context, uri)
                        (size / 1024 * 1000L).coerceAtLeast(1000L)
                    }
                } finally {
                    try {
                        retriever.release()
                    } catch (e: Exception) {
                        // ignore
                    }
                }
            }.mapError { error ->
                MediaError.FileError.ReadFailed(uri.toString(), error)
            }
        }
    }
    
    override suspend fun getAudioInfo(filePath: String): Result<AudioFileInfo> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                val file = File(filePath)
                
                if (!file.exists()) {
                    throw IllegalArgumentException("File not found: $filePath")
                }
                
                // Get basic info
                val name = file.name
                val sizeBytes = file.length()
                val extension = file.extension.lowercase()
                val format = AudioFormat.byExtension(extension)?.name ?: extension
                
                // For now, use mock values for audio properties
                // In production, this would use FFmpeg or MediaMetadataRetriever
                AudioFileInfo(
                    path = filePath,
                    name = name,
                    durationMs = getAudioDuration(filePath).getOrThrow(),
                    sampleRate = 44100,
                    bitDepth = 16,
                    channels = 2,
                    format = format,
                    sizeBytes = sizeBytes,
                    mimeType = AudioFormat.byExtension(extension)?.mimeType,
                )
            }.mapError { error ->
                MediaError.FileError.ReadFailed(filePath, error)
            }
        }
    }
    
    override suspend fun validateAudioFile(filePath: String): Result<Boolean> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                val file = File(filePath)
                if (!file.exists()) {
                    return@runCatchingSuspend false
                }
                
                val extension = file.extension.lowercase()
                SUPPORTED_EXTENSIONS.contains(extension)
            }.mapError { error ->
                MediaError.FileError.ReadFailed(filePath, error)
            }
        }
    }
    
    override suspend fun validateAudioUri(
        context: Context,
        uri: Uri
    ): Result<Boolean> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                val resolver: ContentResolver = context.contentResolver
                val mimeType = resolver.getType(uri)?.lowercase()
                
                mimeType?.let { mt ->
                    SUPPORTED_MIME_TYPES.contains(mt) || VIDEO_MIME_TYPES.contains(mt)
                } ?: false
            }.mapError { error ->
                MediaError.FileError.ReadFailed(uri.toString(), error)
            }
        }
    }
    
    override suspend fun deleteFile(filePath: String): Result<Boolean> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                val file = File(filePath)
                if (file.exists()) {
                    file.delete()
                }
                true
            }.mapError { error ->
                MediaError.FileError.WriteFailed(filePath, error)
            }
        }
    }
    
    override suspend fun cleanupTempFiles(): Result<Int> {
        return withContext(Dispatchers.IO) {
            Result.runCatchingSuspend {
                tempFileManager.cleanup()
            }.mapError { error ->
                MediaError.FileError.WriteFailed("", error)
            }
        }
    }
    
    /**
     * Gets the file path from a URI.
     */
    private fun getFilePathFromUri(context: Context, uri: Uri): String? {
        return try {
            val resolver: ContentResolver = context.contentResolver
            val cursor = resolver.query(uri, null, null, null, null)
            cursor?.use {
                val index = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (it.moveToFirst() && index != -1) {
                    val name = it.getString(index)
                    val tempFile = File.createTempFile(
                        "temp_${UUID.randomUUID()}",
                        ".tmp",
                        context.cacheDir
                    )
                    
                    resolver.openInputStream(uri)?.use { input ->
                        tempFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    
                    tempFile.absolutePath
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error getting file path from URI", e)
            null
        }
    }
    
    /**
     * Gets the file size from a URI.
     */
    private fun getFileSizeFromUri(context: Context, uri: Uri): Long {
        return try {
            val resolver: ContentResolver = context.contentResolver
            val cursor = resolver.query(uri, null, null, null, null)
            cursor?.use {
                val sizeIndex = it.getColumnIndex(OpenableColumns.SIZE)
                if (it.moveToFirst() && sizeIndex != -1) {
                    it.getLong(sizeIndex)
                } else {
                    resolver.openInputStream(uri)?.available()?.toLong() ?: 0L
                }
            } ?: 0L
        } catch (e: Exception) {
            0L
        }
    }
    
    /**
     * Gets the extension from a MIME type.
     */
    private fun getExtensionFromMimeType(mimeType: String?): String {
        return when (mimeType?.lowercase()) {
            "audio/mpeg" -> "mp3"
            "audio/wav", "audio/wave", "audio/x-wav", "audio/vnd.wave" -> "wav"
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/ogg", "application/ogg" -> "ogg"
            "audio/aac" -> "aac"
            "audio/mp4", "video/mp4" -> "m4a"
            "audio/x-ms-wma", "video/x-msvideo" -> "wma"
            "audio/aiff", "audio/x-aiff" -> "aiff"
            "audio/basic" -> "au"
            "audio/x-caf" -> "caf"
            else -> "tmp"
        }
    }
}
