package org.videomator.domain.model.result

import java.io.Serializable

/**
 * A generic sealed class representing the result of an operation.
 *
 * This provides a type-safe way to handle success and error cases
 * without using exceptions for control flow.
 *
 * @param T The type of the success value
 */
sealed class Result<out T> : Serializable {
    
    /**
     * Represents a successful result.
     *
     * @param data The result data
     */
    data class Success<T>(val data: T) : Result<T>()
    
    /**
     * Represents a failed result.
     *
     * @param error The error that occurred
     */
    data class Error(val error: MediaError) : Result<Nothing>()
    
    /**
     * Represents a loading/in-progress state.
     */
    object Loading : Result<Nothing>()
    
    /**
     * Checks if this result is a success.
     */
    val isSuccess: Boolean
        get() = this is Success
    
    /**
     * Checks if this result is an error.
     */
    val isError: Boolean
        get() = this is Error
    
    /**
     * Checks if this result is loading.
     */
    val isLoading: Boolean
        get() = this is Loading
    
    /**
     * Gets the success data if this is a success result.
     *
     * @return The data if successful, null otherwise
     */
    fun getOrNull(): T? {
        return (this as? Success)?.data
    }
    
    /**
     * Gets the error if this is an error result.
     *
     * @return The error if failed, null otherwise
     */
    fun errorOrNull(): MediaError? {
        return (this as? Error)?.error
    }
    
    /**
     * Transforms a success result using a mapper function.
     *
     * @param mapper Function to transform the success value
     * @return New result with transformed value
     */
    fun <R> map(mapper: (T) -> R): Result<R> {
        return when (this) {
            is Success -> Success(mapper(data))
            is Error -> Error(error)
            Loading -> Loading
        }
    }
    
    /**
     * Transforms a success result using a suspend mapper function.
     *
     * @param mapper Suspend function to transform the success value
     * @return New result with transformed value
     */
    suspend fun <R> mapSuspend(mapper: suspend (T) -> R): Result<R> {
        return when (this) {
            is Success -> Success(mapper(data))
            is Error -> Error(error)
            Loading -> Loading
        }
    }
    
    /**
     * Performs an action on success and returns the same result.
     *
     * @param action Action to perform on success
     * @return The original result
     */
    fun onSuccess(action: (T) -> Unit): Result<T> {
        if (this is Success) {
            action(data)
        }
        return this
    }
    
    /**
     * Performs an action on error and returns the same result.
     *
     * @param action Action to perform on error
     * @return The original result
     */
    fun onError(action: (MediaError) -> Unit): Result<T> {
        if (this is Error) {
            action(error)
        }
        return this
    }
    
    /**
     * Folds the result into a single value.
     *
     * @param onLoading Value to return if loading
     * @param onSuccess Function to transform success value
     * @param onError Function to transform error
     * @return The folded value
     */
    fun <R> fold(
        onLoading: () -> R,
        onSuccess: (T) -> R,
        onError: (MediaError) -> R,
    ): R {
        return when (this) {
            Loading -> onLoading()
            is Success -> onSuccess(data)
            is Error -> onError(error)
        }
    }
    
    /**
     * Gets the success data or throws an exception if this is an error.
     *
     * @return The success data
     * @throws AudioException If this is an error result
     */
    fun getOrThrow(): T {
        return when (this) {
            is Success -> data
            is Error -> throw error.toException()
            Loading -> throw AudioException("Cannot get value from Loading result")
        }
    }
    
    /**
     * Gets the success data or returns a default value if this is an error or loading.
     *
     * @param defaultValue Default value to return on error or loading
     * @return The success data or default value
     */
    fun <R> getOrDefault(defaultValue: R): R {
        return when (this) {
            is Success -> data as R
            else -> defaultValue
        }
    }
    
    /**
     * Combines two results. If both are successful, returns a result with both values.
     * If either is an error, returns that error.
     *
     * @param other The other result to combine with
     * @return Combined result
     */
    fun <T2, R> combine(other: Result<T2>, combiner: (T, T2) -> R): Result<R> {
        return when {
            this is Error -> Error(error)
            other is Error -> Error(other.error)
            this is Loading || other is Loading -> Loading
            else -> Success(combiner(this.getOrNull()!!, other.getOrNull()!!))
        }
    }
    
    /**
     * Chains two results. If this is successful, returns the other result.
     * If this is an error, returns this error.
     *
     * @param other The result to chain
     * @return Chained result
     */
    fun <R> flatMap(other: Result<R>): Result<R> {
        return when (this) {
            is Success -> other
            is Error -> Error(error)
            Loading -> Loading
        }
    }
    
    /**
     * Converts this result to a nullable value.
     * Success returns the value, error and loading return null.
     */
    fun toNullable(): T? {
        return getOrNull()
    }

    /**
     * Maps the error's underlying exception to a different MediaError.
     * This allows custom error mapping based on exception types.
     * Only transforms Error results; Success and Loading remain unchanged.
     *
     * @param mapper Function to transform the underlying exception to an MediaError
     * @return New result with potentially transformed error
     */
    fun mapError(mapper: (Throwable) -> MediaError): Result<T> {
        return when (this) {
            is Error -> {
                val originalException = (this.error as? MediaError.Unknown)?.exception
                originalException?.let { ex ->
                    Error(mapper(ex))
                } ?: Error(this.error)
            }
            is Success -> this
            Loading -> Loading
        }
    }
    
    companion object {
        /**
         * Creates a success result.
         */
        fun <T> success(data: T): Result<T> = Success(data)
        
        /**
         * Creates an error result.
         */
        fun <T> error(error: MediaError): Result<T> = Error(error)
        
        /**
         * Creates a loading result.
         */
        fun <T> loading(): Result<T> = Loading
        
        /**
         * Wraps a function to return a result.
         *
         * @param block Function that may throw an exception
         * @return Result containing success or error
         */
        fun <T> runCatching(block: () -> T): Result<T> {
            return try {
                Success(block())
            } catch (e: AudioException) {
                Error(e.toMediaError())
            } catch (e: Exception) {
                Error(MediaError.Unknown(e))
            }
        }
        
        /**
         * Wraps a suspend function to return a result.
         *
         * @param block Suspend function that may throw an exception
         * @return Result containing success or error
         */
        suspend fun <T> runCatchingSuspend(block: suspend () -> T): Result<T> {
            return try {
                Success(block())
            } catch (e: AudioException) {
                Error(e.toMediaError())
            } catch (e: Exception) {
                Error(MediaError.Unknown(e))
            }
        }
        
        /**
         * Creates a Result.Error from an exception.
         */
        fun <T> fromException(e: Exception): Result<T> {
            return when (e) {
                is AudioException -> Error(e.error ?: MediaError.Unknown(e))
                else -> Error(MediaError.Unknown(e))
            }
        }
        
        /**
         * Creates a Result.Error from a throwable.
         */
        fun <T> fromThrowable(t: Throwable): Result<T> {
            return when (t) {
                is Exception -> fromException(t)
                else -> Error(MediaError.Unknown(t))
            }
        }
    }
}

/**
 * Base sealed class for all audio-related errors.
 *
 * Using a sealed class allows for exhaustive when expressions
 * and type-safe error handling.
 */
sealed class MediaError : Serializable {
    
    /**
     * Generic unknown error.
     */
    data class Unknown(val exception: Throwable? = null) : MediaError()
    
    /**
     * File-related errors.
     */
    sealed class FileError : MediaError() {
        data class NotFound(val path: String) : FileError()
        data class PermissionDenied(val path: String, val permission: String) : FileError()
        data class InvalidFormat(val path: String, val expectedFormat: String) : FileError()
        data class ReadFailed(val path: String, val cause: Throwable) : FileError()
        data class WriteFailed(val path: String, val cause: Throwable) : FileError()
        data class AlreadyExists(val path: String) : FileError()
    }
    
    /**
     * Audio processing errors.
     */
    sealed class ProcessingError : MediaError() {
        data class InvalidParameters(val message: String) : ProcessingError()
        data class UnsupportedFormat(val format: String) : ProcessingError()
        data class ProcessingFailed(val operation: String, val cause: Throwable? = null) : ProcessingError()
        data class Timeout(val operation: String) : ProcessingError()
        data class Cancelled(val operation: String) : ProcessingError()
    }
    
    /**
     * Clip-related errors.
     */
    sealed class ClipError : MediaError() {
        data class NotFound(val clipId: String) : ClipError()
        data class InvalidPosition(val message: String) : ClipError()
        data class Overlap(val clipId1: String, val clipId2: String) : ClipError()
        data class OutOfBounds(val clipId: String, val trackId: Int) : ClipError()
    }
    
    /**
     * Track-related errors.
     */
    sealed class TrackError : MediaError() {
        data class NotFound(val trackId: Int) : TrackError()
        data class MaximumReached(val maxTracks: Int) : TrackError()
    }
    
    /**
     * Project-related errors.
     */
    sealed class ProjectError : MediaError() {
        data class NotFound(val projectId: String) : ProjectError()
        data class InvalidName(val name: String, val reason: String) : ProjectError()
        data class SaveFailed(val path: String, val cause: Throwable) : ProjectError()
        data class LoadFailed(val path: String, val cause: Throwable) : ProjectError()
        data class DeleteFailed(val projectId: String, val cause: Throwable) : ProjectError()
    }
    
    /**
     * Playback-related errors.
     */
    sealed class PlaybackError : MediaError() {
        object NoClips : PlaybackError()
        data class InvalidPosition(val positionMs: Long) : PlaybackError()
        data class PlayerError(val message: String, val cause: Throwable? = null) : PlaybackError()
        data class DecodingFailed(val path: String, val cause: Throwable) : PlaybackError()
    }
    
    /**
     * FFmpeg-specific errors.
     */
    sealed class FFmpegError : MediaError() {
        data class InitializationFailed(val cause: Throwable) : FFmpegError()
        data class CommandFailed(val command: String, val exitCode: Int, val errorOutput: String) : FFmpegError()
        data class UnsupportedOperation(val operation: String) : FFmpegError()
        data class MissingDependency(val dependency: String) : FFmpegError()
    }
    
    /**
     * Validation errors.
     */
    sealed class ValidationError : MediaError() {
        data class InvalidValue(val field: String, val value: Any, val message: String) : ValidationError()
        data class OutOfRange(val field: String, val value: Number, val min: Number, val max: Number) : ValidationError()
        data class RequiredFieldMissing(val field: String) : ValidationError()
    }

    /**
     * Video-specific errors (import, probing, thumbnails, rendering).
     */
    sealed class VideoError : MediaError() {
        data class Unknown(val exception: Throwable? = null) : VideoError()
        data class NotFound(val path: String) : VideoError()
        data class InvalidFormat(val path: String, val expectedFormat: String) : VideoError()
        data class UnsupportedCodec(val mimeType: String) : VideoError()
        data class NoVideoTrack(val message: String = "The project has no video track") : VideoError()
        object NoVideoClips : VideoError()
        data class DecodingFailed(val path: String, val cause: Throwable? = null) : VideoError()
        data class EncodingFailed(val operation: String, val cause: Throwable? = null) : VideoError()
        data class RenderingFailed(val operation: String, val cause: Throwable? = null) : VideoError()
        data class MuxingFailed(val outputPath: String, val cause: Throwable? = null) : VideoError()
        data class ThumbnailFailed(val path: String, val cause: Throwable? = null) : VideoError()
        data class Cancelled(val operation: String) : VideoError()
    }

    /**
     * Gets a user-friendly error message.
     *
     * Named `userMessage` (not `getMessage`) to avoid JVM signature clashes
     * with the `message` properties of the nested data classes.
     */
    fun userMessage(): String {
        return when (this) {
            is Unknown -> "An unknown error occurred${exception?.message?.let { ": $it" } ?: ""}"
            
            // File errors
            is FileError.NotFound -> "File not found: ${(this as FileError.NotFound).path}"
            is FileError.PermissionDenied -> "Permission denied for: ${(this as FileError.PermissionDenied).path}"
            is FileError.InvalidFormat -> "Invalid format: ${(this as FileError.InvalidFormat).path}"
            is FileError.ReadFailed -> "Failed to read file: ${(this as FileError.ReadFailed).path}"
            is FileError.WriteFailed -> "Failed to write file: ${(this as FileError.WriteFailed).path}"
            is FileError.AlreadyExists -> "File already exists: ${(this as FileError.AlreadyExists).path}"
            
            // Processing errors
            is ProcessingError.InvalidParameters -> "Invalid parameters: ${(this as ProcessingError.InvalidParameters).message}"
            is ProcessingError.UnsupportedFormat -> "Unsupported format: ${(this as ProcessingError.UnsupportedFormat).format}"
            is ProcessingError.ProcessingFailed -> "Processing failed: ${(this as ProcessingError.ProcessingFailed).operation}"
            is ProcessingError.Timeout -> "Operation timed out: ${(this as ProcessingError.Timeout).operation}"
            is ProcessingError.Cancelled -> "Operation cancelled: ${(this as ProcessingError.Cancelled).operation}"
            
            // Clip errors
            is ClipError.NotFound -> "Clip not found: ${(this as ClipError.NotFound).clipId}"
            is ClipError.InvalidPosition -> "Invalid clip position: ${(this as ClipError.InvalidPosition).message}"
            is ClipError.Overlap -> "Clips overlap"
            is ClipError.OutOfBounds -> "Clip out of bounds"
            
            // Track errors
            is TrackError.NotFound -> "Track not found: ${(this as TrackError.NotFound).trackId}"
            is TrackError.MaximumReached -> "Maximum tracks reached (${(this as TrackError.MaximumReached).maxTracks})"
            
            // Project errors
            is ProjectError.NotFound -> "Project not found: ${(this as ProjectError.NotFound).projectId}"
            is ProjectError.InvalidName -> "Invalid project name: ${(this as ProjectError.InvalidName).name}"
            is ProjectError.SaveFailed -> "Failed to save project"
            is ProjectError.LoadFailed -> "Failed to load project"
            is ProjectError.DeleteFailed -> "Failed to delete project: ${(this as ProjectError.DeleteFailed).projectId}"
            
            // Playback errors
            PlaybackError.NoClips -> "No audio files to play"
            is PlaybackError.InvalidPosition -> "Invalid playback position"
            is PlaybackError.PlayerError -> "Playback error: ${(this as PlaybackError.PlayerError).message}"
            is PlaybackError.DecodingFailed -> "Failed to decode audio file"
            
            // FFmpeg errors
            is FFmpegError.InitializationFailed -> "FFmpeg initialization failed"
            is FFmpegError.CommandFailed -> "FFmpeg command failed"
            is FFmpegError.UnsupportedOperation -> "Unsupported FFmpeg operation"
            is FFmpegError.MissingDependency -> "Missing dependency: ${(this as FFmpegError.MissingDependency).dependency}"
            
            // Validation errors
            is ValidationError.InvalidValue -> "Invalid value for ${(this as ValidationError.InvalidValue).field}"
            is ValidationError.OutOfRange -> "Value out of range for ${(this as ValidationError.OutOfRange).field}"
            is ValidationError.RequiredFieldMissing -> "Required field missing: ${(this as ValidationError.RequiredFieldMissing).field}"

            // Video errors
            is VideoError.Unknown -> "An unknown video error occurred${(this as VideoError.Unknown).exception?.message?.let { ": $it" } ?: ""}"
            is VideoError.NotFound -> "Video file not found: ${(this as VideoError.NotFound).path}"
            is VideoError.InvalidFormat -> "Invalid video format: ${(this as VideoError.InvalidFormat).path}"
            is VideoError.UnsupportedCodec -> "Unsupported video codec: ${(this as VideoError.UnsupportedCodec).mimeType}"
            is VideoError.NoVideoTrack -> (this as VideoError.NoVideoTrack).message
            VideoError.NoVideoClips -> "No video clips to export"
            is VideoError.DecodingFailed -> "Failed to decode video: ${(this as VideoError.DecodingFailed).path}"
            is VideoError.EncodingFailed -> "Video encoding failed: ${(this as VideoError.EncodingFailed).operation}"
            is VideoError.RenderingFailed -> "Video rendering failed: ${(this as VideoError.RenderingFailed).operation}"
            is VideoError.MuxingFailed -> "Failed to write output file: ${(this as VideoError.MuxingFailed).outputPath}"
            is VideoError.ThumbnailFailed -> "Failed to generate thumbnail: ${(this as VideoError.ThumbnailFailed).path}"
            is VideoError.Cancelled -> "Operation cancelled: ${(this as VideoError.Cancelled).operation}"
        }
    }
    
    /**
     * Converts this error to an exception.
     */
    fun toException(): AudioException {
        return AudioException(this.userMessage(), this)
    }
}

/**
 * Base exception class for audio-related exceptions.
 *
 * @property error The associated audio error
 */
open class AudioException(
    message: String,
    val error: MediaError? = null,
) : Exception(message)

/**
 * Extension function to convert AudioException to MediaError.
 */
fun AudioException.toMediaError(): MediaError {
    return error ?: MediaError.Unknown(this)
}

/**
 * Extension function to convert MediaError to AudioException.
 */
fun MediaError.toAudioException(): AudioException {
    return AudioException(this.userMessage(), this)
}

/**
 * Base exception class for video-related exceptions.
 *
 * @property error The associated video error
 */
open class VideoException(
    message: String,
    val error: MediaError? = null,
) : Exception(message)

/**
 * Extension function to convert VideoException to MediaError.
 */
fun VideoException.toMediaError(): MediaError {
    return error ?: MediaError.VideoError.Unknown(this)
}

/**
 * Extension function to convert a video MediaError to VideoException.
 */
fun MediaError.toVideoException(): VideoException {
    return VideoException(this.userMessage(), this)
}


