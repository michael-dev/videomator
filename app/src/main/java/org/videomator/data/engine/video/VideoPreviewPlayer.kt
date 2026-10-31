package org.videomator.data.engine.video

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Preview player for the video editor.
 *
 * Wraps a platform [MediaPlayer] attached to a [Surface] (provided by a
 * SurfaceView inside a Compose AndroidView). The player is always muted:
 * the audio you hear while previewing comes from the real-time
 * [org.videomator.data.engine.playback.AudioMixerEngine], which mixes the
 * audio tracks AND the video clips' soundtracks on a single clock — so the
 * preview video and the audio never drift apart.
 *
 * Usage from the editor ViewModel:
 * - [playClip] when the playhead enters a different clip;
 * - [seekTo] when the user scrubs while paused;
 * - [setPlaying] to follow the transport play/pause state.
 */
class VideoPreviewPlayer(
    private val context: Context,
) {
    companion object {
        private const val TAG = "VideoPreviewPlayer"
        private const val POSITION_POLL_MS = 200L
    }

    private var mediaPlayer: MediaPlayer? = null
    private var surface: Surface? = null
    private var currentPath: String? = null
    private var pendingSeekMs: Long = 0L
    private var wantPlaying = false

    private val mainHandler = Handler(Looper.getMainLooper())

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    /** Current playback position inside the current clip, in milliseconds. */
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _videoSize = MutableStateFlow<Pair<Int, Int>?>(null)
    /**
     * Video dimensions reported by MediaPlayer after prepare. When the player
     * already applies the rotation metadata these are the display (rotated)
     * dimensions; otherwise they are the raw frame dimensions.
     */
    val videoSize: StateFlow<Pair<Int, Int>?> = _videoSize.asStateFlow()

    /** Path of the clip currently loaded in the player. */
    val currentClipPath: String?
        get() = currentPath

    private val positionPoller = object : Runnable {
        override fun run() {
            val mp = mediaPlayer
            if (mp != null && _isPlaying.value) {
                try {
                    _positionMs.value = mp.currentPosition.toLong().coerceAtLeast(0L)
                } catch (e: Exception) {
                    // player in a transient state; skip this round
                }
                mainHandler.postDelayed(this, POSITION_POLL_MS)
            }
        }
    }

    /**
     * Attaches a rendering surface. Safe to call before or after a clip is
     * loaded; the player re-attaches to the new surface.
     */
    fun attachSurface(surface: Surface?) {
        this.surface = surface
        val mp = mediaPlayer
        if (mp != null && surface != null) {
            try {
                mp.setSurface(surface)
            } catch (e: Exception) {
                Log.w(TAG, "Cannot attach surface", e)
            }
        }
    }

    /**
     * Loads [path] (a local file) and seeks to [fromSourceMs]. When the
     * clip is already loaded, only seeks. Starts playback when the
     * transport wants to be playing.
     */
    fun playClip(path: String, fromSourceMs: Long) {
        if (path.isBlank()) return
        if (mediaPlayer != null && currentPath == path) {
            seekTo(fromSourceMs)
            return
        }
        releasePlayer()
        currentPath = path
        pendingSeekMs = fromSourceMs.coerceAtLeast(0L)
        wantPlaying = wantPlaying // keep transport state
        try {
            val mp = MediaPlayer()
            mp.setDataSource(context, Uri.fromFile(File(path)))
            surface?.let { mp.setSurface(it) }
            // Letterbox (SCALE_TO_FIT): the video keeps its aspect ratio inside
            // the preview surface — no squashing/stretching for portrait or
            // unusual sizes; the bars stay black like the surface background.
            mp.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT)
            // Preview is always muted: audio comes from the mixer engine.
            mp.setVolume(0f, 0f)
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            mp.setOnPreparedListener { player ->
                try {
                    Log.d(TAG, "MediaPlayer video size: ${player.videoWidth}x${player.videoHeight}")
                    _videoSize.value = player.videoWidth to player.videoHeight
                    player.seekTo(pendingSeekMs.toInt())
                    _positionMs.value = pendingSeekMs
                    if (wantPlaying) {
                        player.start()
                        _isPlaying.value = true
                        mainHandler.removeCallbacks(positionPoller)
                        mainHandler.post(positionPoller)
                    } else {
                        _isPlaying.value = false
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "onPrepared failed", e)
                }
            }
            mp.setOnCompletionListener {
                _isPlaying.value = false
                mainHandler.removeCallbacks(positionPoller)
            }
            mp.setOnErrorListener { _, what, extra ->
                Log.e(TAG, "MediaPlayer error: what=$what extra=$extra")
                _isPlaying.value = false
                mainHandler.removeCallbacks(positionPoller)
                true
            }
            mediaPlayer = mp
            mp.prepareAsync()
        } catch (e: Exception) {
            Log.e(TAG, "Cannot play $path", e)
            releasePlayer()
        }
    }

    /** Starts or pauses playback of the current clip. */
    fun setPlaying(playing: Boolean) {
        wantPlaying = playing
        val mp = mediaPlayer ?: return
        try {
            if (playing) {
                if (!mp.isPlaying) {
                    mp.start()
                    _isPlaying.value = true
                    mainHandler.removeCallbacks(positionPoller)
                    mainHandler.post(positionPoller)
                }
            } else {
                if (mp.isPlaying) {
                    mp.pause()
                }
                _isPlaying.value = false
                mainHandler.removeCallbacks(positionPoller)
                _positionMs.value = try {
                    mp.currentPosition.toLong().coerceAtLeast(0L)
                } catch (e: Exception) {
                    _positionMs.value
                }
            }
        } catch (e: IllegalStateException) {
            // Player not prepared yet: the pending state applies on prepared
        }
    }

    /** Seeks inside the current clip (shows the frame when paused). */
    fun seekTo(sourceMs: Long) {
        pendingSeekMs = sourceMs.coerceAtLeast(0L)
        val mp = mediaPlayer ?: return
        try {
            mp.seekTo(pendingSeekMs.toInt())
            _positionMs.value = pendingSeekMs
        } catch (e: IllegalStateException) {
            // not prepared yet; pendingSeekMs applies on prepared
        }
    }

    /** True while the player has a loaded clip. */
    fun hasClip(): Boolean = mediaPlayer != null

    /** Releases the player (call when the editor leaves the screen). */
    fun release() {
        releasePlayer()
        surface = null
    }

    private fun releasePlayer() {
        mainHandler.removeCallbacks(positionPoller)
        try {
            mediaPlayer?.release()
        } catch (e: Exception) {
            // ignore
        }
        mediaPlayer = null
        currentPath = null
        _isPlaying.value = false
        _positionMs.value = 0L
        _videoSize.value = null
    }
}
