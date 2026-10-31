package org.videomator.data.di

import android.content.Context
import org.videomator.data.engine.playback.AudioMixerEngine
import org.videomator.data.engine.playback.AudioPcmCache
import org.videomator.data.engine.playback.Metronome
import org.videomator.data.engine.playback.MicRecorder
import org.videomator.data.engine.video.MediaCodecVideoProcessor
import org.videomator.data.engine.video.VideoPreviewPlayer
import org.videomator.data.engine.video.VideoThumbnailCache
import org.videomator.data.file.FileManager
import org.videomator.data.file.TempFileManager
import org.videomator.data.repository.AppSettingsRepositoryImpl
import org.videomator.data.repository.AudioRepositoryImpl
import org.videomator.data.repository.ProjectRepositoryImpl
import org.videomator.data.repository.VideoRepositoryImpl
import org.videomator.domain.repository.AppSettingsRepository
import org.videomator.domain.repository.AudioRepository
import org.videomator.domain.repository.ProjectRepository
import org.videomator.domain.repository.VideoProcessingRepository
import org.videomator.domain.repository.VideoRepository
import org.videomator.domain.usecase.project.ImportAudioUseCase
import org.videomator.domain.usecase.project.RecordAudioUseCase
import org.videomator.domain.usecase.video.ExportVideoUseCase
import org.videomator.domain.usecase.video.GenerateThumbnailUseCase
import org.videomator.domain.usecase.video.ImportVideoUseCase
import java.io.File

/**
 * Dependency Injection module for Videomator.
 *
 * This module provides all the dependencies needed by the application.
 * It uses a simple service locator pattern that can be easily replaced
 * with Hilt, Koin, or any other DI framework.
 *
 * All engines are built on the Android platform APIs only
 * (MediaExtractor/MediaCodec/MediaMuxer/AudioTrack): there is no mock
 * mode anymore — the legacy FFmpeg pipeline and the old screens were
 * removed in v0.3.0 (see docs/CHANGELOG.md).
 *
 * Usage:
 * ```kotlin
 * // Initialize in Application class
 * AppModule.initialize(context)
 *
 * // Get dependencies
 * val audioRepository = AppModule.audioRepository
 * val projectRepository = AppModule.projectRepository
 * ```
 */
object AppModule {

    // Context (set during initialization)
    private lateinit var applicationContext: Context

    // Lazy-initialized dependencies
    private val _fileManager: FileManager by lazy { FileManager(applicationContext) }
    private val _tempFileManager: TempFileManager by lazy { TempFileManager(applicationContext) }
    private val _audioRepository: AudioRepository by lazy {
        AudioRepositoryImpl(
            context = applicationContext,
            tempFileManager = _tempFileManager,
        )
    }
    private val _projectRepository: ProjectRepository by lazy {
        ProjectRepositoryImpl(
            context = applicationContext,
        )
    }
    private val _videoRepository: VideoRepository by lazy {
        VideoRepositoryImpl(
            context = applicationContext,
            tempFileManager = _tempFileManager,
        )
    }
    private val _appSettingsRepository: AppSettingsRepository by lazy {
        AppSettingsRepositoryImpl(
            context = applicationContext,
        )
    }

    // Real-time playback engine (single AudioTrack for the whole app)
    private val _audioPcmCache: AudioPcmCache by lazy { AudioPcmCache(applicationContext) }
    private val _audioMixerEngine: AudioMixerEngine by lazy { AudioMixerEngine(_audioPcmCache) }
    private val _micRecorder: MicRecorder by lazy { MicRecorder() }
    // Metronome on its own AudioTrack, phase-locked to the mixer position
    private val _metronome: Metronome by lazy {
        Metronome(
            positionMs = { _audioMixerEngine.positionMs.value },
            isPlaying = { _audioMixerEngine.isPlaying },
        )
    }

    // Video engine: MediaCodec renderer + preview player + thumbnail cache
    private val _videoProcessingRepository: VideoProcessingRepository by lazy {
        MediaCodecVideoProcessor(
            context = applicationContext,
            audioMixerEngine = _audioMixerEngine,
            pcmCache = _audioPcmCache,
            videoRepository = _videoRepository,
        )
    }
    private val _videoPreviewPlayer: VideoPreviewPlayer by lazy {
        VideoPreviewPlayer(applicationContext)
    }
    private val _videoThumbnailCache: VideoThumbnailCache by lazy {
        VideoThumbnailCache(applicationContext, _videoRepository)
    }

    // Use case instances
    private val _importAudioUseCase: ImportAudioUseCase by lazy {
        ImportAudioUseCase(
            audioRepository = _audioRepository,
            projectRepository = _projectRepository,
        )
    }
    private val _recordAudioUseCase: RecordAudioUseCase by lazy {
        RecordAudioUseCase(
            audioRepository = _audioRepository,
        )
    }
    private val _importVideoUseCase: ImportVideoUseCase by lazy {
        ImportVideoUseCase(
            videoRepository = _videoRepository,
            projectRepository = _projectRepository,
        )
    }
    private val _exportVideoUseCase: ExportVideoUseCase by lazy {
        ExportVideoUseCase(
            videoProcessingRepository = _videoProcessingRepository,
        )
    }
    private val _generateThumbnailUseCase: GenerateThumbnailUseCase by lazy {
        GenerateThumbnailUseCase(
            videoRepository = _videoRepository,
        )
    }

    // Public accessors
    /** Application context (available after [initialize]). */
    val appContext: Context get() = applicationContext
    val fileManager: FileManager get() = _fileManager
    val tempFileManager: TempFileManager get() = _tempFileManager
    val audioRepository: AudioRepository get() = _audioRepository
    val projectRepository: ProjectRepository get() = _projectRepository
    val videoRepository: VideoRepository get() = _videoRepository
    val videoProcessingRepository: VideoProcessingRepository get() = _videoProcessingRepository
    val appSettingsRepository: AppSettingsRepository get() = _appSettingsRepository

    val importAudioUseCase: ImportAudioUseCase get() = _importAudioUseCase
    val recordAudioUseCase: RecordAudioUseCase get() = _recordAudioUseCase
    val micRecorder: MicRecorder get() = _micRecorder
    val metronome: Metronome get() = _metronome
    val importVideoUseCase: ImportVideoUseCase get() = _importVideoUseCase
    val exportVideoUseCase: ExportVideoUseCase get() = _exportVideoUseCase
    val generateThumbnailUseCase: GenerateThumbnailUseCase get() = _generateThumbnailUseCase
    val audioPcmCache: AudioPcmCache get() = _audioPcmCache
    val audioMixerEngine: AudioMixerEngine get() = _audioMixerEngine
    val videoPreviewPlayer: VideoPreviewPlayer get() = _videoPreviewPlayer
    val videoThumbnailCache: VideoThumbnailCache get() = _videoThumbnailCache

    /**
     * Initializes the AppModule with the application context.
     *
     * @param context Application context
     */
    fun initialize(context: Context) {
        applicationContext = context.applicationContext
    }

    /**
     * Deletes stale temporary files (renders / exports / thumbnails / temp
     * dir inside `cacheDir`) older than [maxAgeMs]. Durable data — imported
     * media, recordings, merged renders and project thumbnails in `filesDir`,
     * and the project JSONs — is never touched. Runs on a background thread;
     * safe to call once at startup.
     */
    fun cleanupStaleTempFiles(maxAgeMs: Long = 24L * 60 * 60 * 1000) {
        kotlin.concurrent.thread(name = "videomator-temp-cleanup") {
            try {
                val now = System.currentTimeMillis()
                listOf("renders", "export", "thumbs", "videomator_temp").forEach { name ->
                    File(applicationContext.cacheDir, name).listFiles()?.forEach { f ->
                        try {
                            if (now - f.lastModified() > maxAgeMs) f.deleteRecursively()
                        } catch (_: Exception) {
                        }
                    }
                }
            } catch (_: Exception) {
                // best-effort cleanup
            }
        }
    }
}
