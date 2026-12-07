package org.videomator.data.engine.playback

import org.videomator.domain.model.video.VideoTransitions
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import org.videomator.domain.model.audio.Project
import org.videomator.domain.model.audio.Track
import org.videomator.domain.model.audio.TrackClip
import org.videomator.domain.model.state.PlaybackState
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Real-time multi-track mixing engine for the editor timeline.
 *
 * The engine renders the whole project (all tracks, all clips) into a single
 * stereo output using [AudioTrack] in streaming mode. Editing operations are
 * non-destructive: the mixer reads the current [Project] snapshot on every
 * buffer, so volume/speed/fade/trim changes made while playing are heard
 * immediately, like in professional NLEs.
 *
 * Per clip the mixer honors:
 * - position and non-destructive trims ([TrackClip.startTrimMs], [TrackClip.endTrimMs]);
 * - speed (linear resampling, pitch follows speed like classic varispeed);
 * - pitch in semitones (pre-computed pitch-shifted buffer, duration preserved);
 * - volume and fade in/out (linear amplitude envelope);
 * - per track volume, mute and solo.
 */
class AudioMixerEngine(
    private val pcmCache: AudioPcmCache,
) {

    companion object {
        private const val TAG = "AudioMixerEngine"
        private const val SAMPLE_RATE = AudioPcmCache.SAMPLE_RATE
        private const val CHANNELS = AudioPcmCache.CHANNELS

        /** Frames rendered per mixing pass (~23 ms at 44.1 kHz). */
        internal const val CHUNK_FRAMES = 1024

        /**
         * Mixes one clip into [out], starting at timeline frame [fromFrame].
         *
         * Pure function (no Android dependencies) so the mixing math can be
         * unit-tested on the JVM.
         *
         * Positions are handled in **frames**, never rounded to whole
         * milliseconds: quantizing to integer ms would make ~44 consecutive
         * output frames read the same source frame (1 ms sample-and-hold) and
         * audibly distort playback.
         *
         * @param clip Clip to render (trims, speed, volume, fades)
         * @param trackGain Gain of the clip's track (mute/solo/volume)
         * @param fromFrame Absolute timeline position of [out]'s first frame
         * @param frames Number of frames to fill in [out]
         * @param pcm Interleaved stereo source PCM at [SAMPLE_RATE]
         * @param out Output buffer; frames outside the clip keep their
         *   current (zero) value
         * @param trackPan Stereo pan of the clip's track (-1 left .. +1 right,
         *   0 = center); applied as constant-power-ish linear gains
         */
        internal fun mixClipPcmInto(
            clip: TrackClip,
            trackGain: Float,
            fromFrame: Long,
            frames: Int,
            pcm: ShortArray,
            out: ShortArray,
            trackPan: Float = 0f,
        ) {
            if (pcm.isEmpty() || frames <= 0) return
            val clipDurMs = clip.timelineDurationMs
            if (clipDurMs <= 0) return

            // Clip window on the timeline, in whole frames
            val framesPerMs = SAMPLE_RATE / 1000.0
            val clipStartFrame = (clip.timelineStartMs * framesPerMs).roundToLong()
            val clipEndFrame = ((clip.timelineStartMs + clipDurMs) * framesPerMs).roundToLong()
            if (fromFrame >= clipEndFrame || fromFrame + frames <= clipStartFrame) return

            val totalFrames = pcm.size / CHANNELS
            val speed = clip.speed.coerceAtLeast(0.05f)
            val clipVolume = clip.volume.coerceIn(0f, TrackClip.MAX_VOLUME)
            val baseGain = clipVolume * trackGain
            val startTrimFrames = clip.startTrimMs * framesPerMs

            for (i in 0 until frames) {
                val absFrame = fromFrame + i
                if (absFrame < clipStartFrame || absFrame >= clipEndFrame) continue
                val relFrames = absFrame - clipStartFrame
                // Whole milliseconds are fine for the fade envelope
                val relMs = (relFrames * 1000.0 / SAMPLE_RATE).toLong()
                val envGain = clip.fadeGainAt(relMs, clipDurMs)
                val g = baseGain * envGain
                if (g <= 0f) continue

                // Source position in frames (trim + speed), double precision
                val srcPos = startTrimFrames + relFrames.toDouble() * speed
                if (srcPos < 0) continue
                val f0 = srcPos.toInt()
                if (f0 >= totalFrames) break
                val frac = (srcPos - f0).toFloat()
                val f1 = min(f0 + 1, totalFrames - 1)

                val outIdx = i * CHANNELS
                val l = pcm[f0 * CHANNELS] + (pcm[f1 * CHANNELS] - pcm[f0 * CHANNELS]) * frac
                val r = pcm[f0 * CHANNELS + 1] + (pcm[f1 * CHANNELS + 1] - pcm[f0 * CHANNELS + 1]) * frac

                // Track pan: -1 = full left, +1 = full right, 0 = both
                val pan = trackPan.coerceIn(-1f, 1f)
                val gL = g * (1f - maxOf(pan, 0f))
                val gR = g * (1f - maxOf(-pan, 0f))

                val mixedL = out[outIdx] + l * gL
                val mixedR = out[outIdx + 1] + r * gR
                out[outIdx] = when {
                    mixedL > Short.MAX_VALUE -> Short.MAX_VALUE
                    mixedL < Short.MIN_VALUE -> Short.MIN_VALUE
                    else -> mixedL.toInt().toShort()
                }
                out[outIdx + 1] = when {
                    mixedR > Short.MAX_VALUE -> Short.MAX_VALUE
                    mixedR < Short.MIN_VALUE -> Short.MIN_VALUE
                    else -> mixedR.toInt().toShort()
                }
            }
        }
    }

    /** Latest project snapshot; updated by the ViewModel on every edit. */
    @Volatile
    private var project: Project? = null

    private var audioTrack: AudioTrack? = null
    private var mixThread: Thread? = null

    private val playing = java.util.concurrent.atomic.AtomicBoolean(false)

    private val _positionMs = MutableStateFlow(0L)
    /** Current playback position in milliseconds (also updated while stopped). */
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _playbackState = MutableStateFlow<PlaybackState>(PlaybackState.Stopped)
    /** Current playback state. */
    val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    /**
     * Publishes a new project snapshot. Safe to call while playing:
     * the next mixing pass picks it up.
     */
    fun updateProject(project: Project) {
        this.project = project
    }

    val isPlaying: Boolean get() = playing.get()

    /**
     * Starts playback from the given timeline position.
     * Any current playback is stopped first.
     */
    fun play(fromMs: Long) {
        stopStream()
        val track = obtainAudioTrack()
        val start = fromMs.coerceAtLeast(0L)
        _positionMs.value = start
        playing.set(true)
        _playbackState.value = PlaybackState.Playing
        track.play()
        mixThread = Thread({
            mixLoop(track, start)
        }, "AudioMixerThread").apply {
            priority = Thread.MAX_PRIORITY - 1
            start()
        }
    }

    /**
     * Pauses playback and returns the paused position in ms.
     */
    fun pause(): Long {
        val pos = _positionMs.value
        stopStream()
        _playbackState.value = PlaybackState.Paused
        return pos
    }

    /**
     * Stops playback and resets the given position.
     */
    fun stop(atMs: Long = 0L) {
        stopStream()
        _positionMs.value = atMs.coerceAtLeast(0L)
        _playbackState.value = PlaybackState.Stopped
    }

    /**
     * Seeks to the given position. When playing, playback continues from
     * the new position; when stopped, only the position flow is updated.
     */
    fun seekTo(positionMs: Long) {
        val pos = positionMs.coerceAtLeast(0L)
        if (playing.get()) {
            play(pos)
        } else {
            _positionMs.value = pos
        }
    }

    /**
     * Releases all native resources. The engine cannot be used afterwards.
     */
    fun release() {
        stopStream()
        try {
            audioTrack?.release()
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing AudioTrack", e)
        }
        audioTrack = null
    }

    // ------------------------------------------------------------------
    // Real-time stream
    // ------------------------------------------------------------------

    private fun obtainAudioTrack(): AudioTrack {
        val existing = audioTrack
        if (existing != null) {
            existing.flush()
            return existing
        }
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(minBuf * 2, CHUNK_FRAMES * CHANNELS * 2 * 4))
            .build()
        audioTrack = track
        return track
    }

    private fun stopStream() {
        playing.set(false)
        mixThread?.let { t ->
            // The mix loop exits after the current write (bounded by the
            // buffer size, ~100 ms). Wait for it unconditionally: a leftover
            // thread would keep writing to the same AudioTrack and make the
            // next play() run at N x speed (audio and playhead race ahead,
            // video drift-correction stutters).
            try {
                t.join()
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        mixThread = null
        try {
            audioTrack?.pause()
            audioTrack?.flush()
        } catch (e: Exception) {
            // ignore
        }
    }

    private fun mixLoop(track: AudioTrack, startMs: Long) {
        val chunk = ShortArray(CHUNK_FRAMES * CHANNELS)
        // Frame-accurate start: rounding to whole ms here would skip/repeat
        // up to 44 frames at every chunk boundary (periodic glitch).
        val startFrame = startMs * SAMPLE_RATE / 1000
        var framesWritten = 0L
        while (playing.get()) {
            val proj = project
            val totalFrames = (proj?.totalDurationMs ?: 0L) * SAMPLE_RATE / 1000
            if (proj == null || startFrame + framesWritten >= totalFrames) {
                // Reached the end of the project
                playing.set(false)
                _positionMs.value = proj?.totalDurationMs ?: 0L
                _playbackState.value = PlaybackState.Completed
                break
            }
            mixChunk(proj, startFrame + framesWritten, CHUNK_FRAMES, chunk)
            track.write(chunk, 0, chunk.size)
            framesWritten += CHUNK_FRAMES
            // Report position from the AudioTrack playback head for accuracy
            val head = track.playbackHeadPosition
            _positionMs.value = startMs + head * 1000 / SAMPLE_RATE
        }
    }

    // ------------------------------------------------------------------
    // Mixing core (shared by real-time playback and offline export)
    // ------------------------------------------------------------------

    /**
     * Mixes [frames] frames of audio starting at timeline frame [fromFrame].
     * [out] is filled with frames * CHANNELS interleaved samples.
     *
     * Both audio tracks and video tracks contribute: a video clip's
     * soundtrack is mixed exactly like an audio clip (see
     * [org.videomator.domain.model.video.VideoClip.asAudioClip]), so video
     * projects preview and export with a single audio clock.
     */
    internal fun mixChunk(project: Project, fromFrame: Long, frames: Int, out: ShortArray) {
        java.util.Arrays.fill(out, 0.toShort())
        val anySolo = project.tracks.any { it.isSolo }
        // Clip transitions on the base video track: soundtracks around a cut
        // are extended/faded (see VideoTransitions.applyAudioEdges)
        val transitionPlan = VideoTransitions.audioPlan(project)

        for (track in project.tracks) {
            val trackGain = when {
                track.isMuted -> 0f
                anySolo && !track.isSolo -> 0f
                else -> track.volume
            }
            if (trackGain <= 0f) continue
            for (clip in track.clips) {
                val mixed = VideoTransitions.adjustAudio(clip, clip.linkedVideoClipId, transitionPlan)
                mixClipInto(mixed, trackGain, track.pan, fromFrame, frames, out)
            }
        }

        // Video clips contribute their soundtrack to the mix — unless the
        // video has a linked audio layer (shadow clip on an audio track),
        // which is already mixed above: never double-count the same audio
        val shadowedVideoIds = project.linkedVideoClipIds
        for (videoTrack in project.videoTracks) {
            if (videoTrack.isMuted) continue
            for (clip in videoTrack.clips) {
                if (clip.id in shadowedVideoIds) continue
                val mixed = VideoTransitions.adjustAudio(clip.asAudioClip(), clip.id, transitionPlan)
                mixClipInto(mixed, 1f, 0f, fromFrame, frames, out)
            }
        }
    }

    private fun mixClipInto(
        clip: TrackClip,
        trackGain: Float,
        trackPan: Float,
        fromFrame: Long,
        frames: Int,
        out: ShortArray,
    ) {
        val audio = pcmCache.getPlayable(clip)
        if (audio == null || audio.pcm.isEmpty()) {
            pcmCache.getBase(clip.uri) // keep reference hot
            return
        }
        mixClipPcmInto(clip, trackGain, fromFrame, frames, audio.pcm, out, trackPan)
    }

    /**
     * Renders the whole project to interleaved stereo PCM (offline mixdown),
     * used for export and for rendering merged clips.
     *
     * Cancellable: the loop checks the coroutine context periodically, so a
     * cancelled export does not keep burning CPU.
     *
     * @param project Project to render
     * @param onProgress Progress callback (0..1)
     * @return The rendered PCM data and its duration in ms.
     */
    suspend fun renderOffline(
        project: Project,
        onProgress: (Float) -> Unit = {},
    ): RenderedPcm {
        val durationMs = project.totalDurationMs
        val totalFrames = (durationMs * SAMPLE_RATE / 1000).toInt()
        val out = ShortArray(totalFrames * CHANNELS)
        val chunk = ShortArray(CHUNK_FRAMES * CHANNELS)
        var rendered = 0
        var frame = 0
        while (frame < totalFrames) {
            currentCoroutineContext().ensureActive()
            val toMix = minOf(CHUNK_FRAMES, totalFrames - frame)
            mixChunk(project, frame.toLong(), toMix, chunk)
            java.lang.System.arraycopy(chunk, 0, out, frame * CHANNELS, toMix * CHANNELS)
            frame += toMix
            rendered++
            if (rendered % 32 == 0) {
                onProgress(frame.toFloat() / totalFrames.coerceAtLeast(1))
            }
        }
        onProgress(1f)
        return RenderedPcm(out, durationMs)
    }

    /**
     * Renders only the clips of a single track between two timeline positions,
     * used for the "merge clips" operation.
     */
    suspend fun renderTrackRange(
        track: Track,
        fromMs: Long,
        toMs: Long,
    ): RenderedPcm {
        // Build a temporary single-track project covering the range
        val tempTrack = track.copy(isMuted = false, isSolo = false, volume = 1f)
        val padBefore = fromMs.coerceAtLeast(0)
        val shifted = tempTrack.copy(
            clips = tempTrack.clips
                .filter { it.timelineEndMs > fromMs && it.timelineStartMs < toMs }
                .map { it.copy(offsetMs = it.offsetMs - padBefore) }
                .toMutableList()
        )
        val shiftedTrack = Track(
            id = shifted.id,
            name = shifted.name,
            clips = shifted.clips,
            volume = 1f,
        )
        val tempProject = Project(
            name = "range",
            tracks = listOf(shiftedTrack),
        )
        val rendered = renderOffline(tempProject)
        // Trim to the requested range
        val startFrame = 0
        val endFrame = min(
            ((toMs - fromMs) * SAMPLE_RATE / 1000).toInt(),
            rendered.pcm.size / CHANNELS,
        )
        val frames = (endFrame - startFrame).coerceAtLeast(0)
        val pcm = rendered.pcm.copyOfRange(0, frames * CHANNELS)
        return RenderedPcm(pcm, frames * 1000L / SAMPLE_RATE)
    }
}

/**
 * Result of an offline render.
 *
 * @property pcm Interleaved stereo 16-bit PCM at 44.1 kHz
 * @property durationMs Rendered duration in milliseconds
 */
class RenderedPcm(
    val pcm: ShortArray,
    val durationMs: Long,
)
