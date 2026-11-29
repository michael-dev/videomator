package org.videomator.data.engine.video

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Seeks to [ms] showing the exact frame at that position. The single-arg
 * [MediaPlayer.seekTo] uses SEEK_PREVIOUS_SYNC, which snaps back to the
 * previous keyframe (playhead at 5.3 s shows the 5.0 s frame with 1 s
 * keyframes); SEEK_CLOSEST (API 26+) shows the frame at the playhead.
 */
internal fun MediaPlayer.seekToExactFrame(ms: Long) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        seekTo(ms, MediaPlayer.SEEK_CLOSEST)
    } else {
        // SEEK_CLOSEST requires API 26.
        seekTo(ms.toInt())
    }
}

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
        private const val POSITION_POLL_MS = 100L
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

    // --- Standby player: the next clip, prepared in advance (no surface) so
    // that switching at the cut is instant. Without it, releasing the old
    // player immediately leaves its last frame on the surface until the new
    // one finishes preparing — a visible flash of the previous clip.
    private var standby: MediaPlayer? = null
    private var standbyPath: String? = null
    private var standbyReady = false
    private var pendingSwapPath: String? = null
    private var pendingSwapMs = 0L

    private fun configurePlayer(mp: MediaPlayer) {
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
    }

    /**
     * Prepares [path] in a standby player (without a surface) so a later
     * [playClip] for the same path can swap in immediately at the cut.
     */
    fun preloadClip(path: String) {
        if (path.isBlank() || path == currentPath || path == standbyPath) return
        releaseStandby()
        try {
            val mp = MediaPlayer()
            mp.setDataSource(context, Uri.fromFile(File(path)))
            configurePlayer(mp)
            mp.setOnPreparedListener {
                if (standbyPath == path) {
                    standbyReady = true
                    if (pendingSwapPath == path) adoptStandby(pendingSwapMs)
                }
            }
            mp.setOnErrorListener { _, what, extra ->
                Log.e(TAG, "Standby player error: what=$what extra=$extra")
                if (standbyPath == path) releaseStandby()
                true
            }
            standby = mp
            standbyPath = path
            standbyReady = false
            mp.prepareAsync()
        } catch (e: Exception) {
            Log.e(TAG, "Cannot preload $path", e)
            releaseStandby()
        }
    }

    /**
     * Loads [path] (a local file) and seeks to [fromSourceMs]. When the
     * clip is already loaded, only seeks. For a different clip: if a preloaded
     * standby is ready, swap to it at once; otherwise pause the current
     * player (it keeps showing the frame at the cut) and swap as soon as the
     * standby finishes preparing.
     */
    fun playClip(path: String, fromSourceMs: Long) {
        if (path.isBlank()) return
        if (mediaPlayer != null && currentPath == path) {
            seekTo(fromSourceMs)
            return
        }
        val target = fromSourceMs.coerceAtLeast(0L)
        if (standbyPath == path && standbyReady) {
            adoptStandby(target)
            return
        }
        pendingSwapPath = path
        pendingSwapMs = target
        try {
            mediaPlayer?.pause()
        } catch (_: Exception) {
        }
        if (standbyPath != path || standby == null) preloadClip(path)
        if (standbyPath == path && standbyReady) adoptStandby(target)
    }

    /** Makes the prepared standby player the current one and releases the old. */
    private fun adoptStandby(sourceMs: Long) {
        val mp = standby ?: return
        val path = standbyPath ?: return
        standby = null
        standbyPath = null
        standbyReady = false
        pendingSwapPath = null
        val old = mediaPlayer
        currentPath = path
        pendingSeekMs = sourceMs
        try {
            // Detach and release the old player FIRST (listeners cleared so a
            // late error/completion from it cannot touch the shared state),
            // then attach the new one: never two producers on one surface.
            old?.let {
                try {
                    it.setOnErrorListener(null)
                    it.setOnCompletionListener(null)
                    it.setSurface(null)
                } catch (_: Exception) {
                }
                try {
                    it.release()
                } catch (_: Exception) {
                }
            }
            surface?.let { mp.setSurface(it) }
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
            Log.d(TAG, "MediaPlayer video size: ${mp.videoWidth}x${mp.videoHeight}")
            _videoSize.value = mp.videoWidth to mp.videoHeight
            mp.seekToExactFrame(sourceMs)
            _positionMs.value = sourceMs
            mediaPlayer = mp
            if (wantPlaying) {
                mp.start()
                _isPlaying.value = true
                mainHandler.removeCallbacks(positionPoller)
                mainHandler.post(positionPoller)
            } else {
                _isPlaying.value = false
            }
        } catch (e: Exception) {
            Log.w(TAG, "Cannot adopt standby $path", e)
        }
    }

    private fun releaseStandby() {
        try {
            standby?.release()
        } catch (_: Exception) {
        }
        standby = null
        standbyPath = null
        standbyReady = false
    }

    /** Starts or pauses playback of the current clip. */
    fun setPlaying(playing: Boolean) {
        wantPlaying = playing
        // While a clip swap is pending the old player is paused on purpose;
        // the standby player will be started (or not) when it is adopted.
        if (pendingSwapPath != null) return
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
            mp.seekToExactFrame(pendingSeekMs)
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
        releaseStandby()
        pendingSwapPath = null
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
