package org.videomator.data.engine.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Metronome for the editor: plays a click on every beat while the transport
 * is playing, with an accented downbeat every [beatsPerBar] beats.
 *
 * It uses its own [AudioTrack] (separate from the mixer's), so it can run
 * alongside playback without touching the mix loop. Beat phase is derived
 * from the shared playback position ([positionMs]), so seeks and pauses keep
 * the click grid aligned with the timeline.
 *
 * @property positionMs Supplies the current playback position in ms
 * @property isPlaying Supplies whether the transport is playing
 */
class Metronome(
    private val positionMs: () -> Long,
    private val isPlaying: () -> Boolean,
) {
    companion object {
        private const val TAG = "Metronome"
        const val SAMPLE_RATE = AudioPcmCache.SAMPLE_RATE
        const val CLICK_MS = 30
        const val MIN_BPM = 30f
        const val MAX_BPM = 300f
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var audioTrack: AudioTrack? = null
    private var job: Job? = null

    @Volatile private var enabled = false
    @Volatile private var bpm = 120f
    @Volatile private var beatsPerBar = 4

    /** Enables/disables the metronome and sets its tempo. */
    fun setEnabled(on: Boolean, bpm: Float = this.bpm, beatsPerBar: Int = this.beatsPerBar) {
        this.bpm = bpm.coerceIn(MIN_BPM, MAX_BPM)
        this.beatsPerBar = beatsPerBar.coerceIn(1, 12)
        if (on == enabled) return
        enabled = on
        if (on) startLoop() else stopLoop()
    }

    /** Updates the tempo (takes effect on the next beat). */
    fun setBpm(bpm: Float) {
        this.bpm = bpm.coerceIn(MIN_BPM, MAX_BPM)
    }

    fun isEnabled(): Boolean = enabled

    private fun startLoop() {
        stopLoop()
        job = scope.launch {
            var lastClickBeat = -1L
            while (enabled && isActive) {
                if (!isPlaying()) {
                    lastClickBeat = -1L
                    delay(50)
                    continue
                }
                val beatMs = 60000.0 / bpm
                val pos = positionMs()
                val beatIndex = (pos / beatMs).toLong()
                val nextBeatPos = ((beatIndex + 1) * beatMs).toLong()
                if (nextBeatPos == lastClickBeat) {
                    delay(20)
                    continue
                }
                // Wait until the beat (position advances in real time)
                val waitMs = (nextBeatPos - pos).coerceIn(0L, 2000L)
                delay(waitMs)
                if (!enabled || !isActive) break
                // Do not click when playback was paused during the wait
                if (!isPlaying()) {
                    lastClickBeat = -1L
                    continue
                }
                // The position may have been seeked during the wait
                val posNow = positionMs()
                val idxNow = (posNow / beatMs).toLong()
                if (idxNow != beatIndex) {
                    lastClickBeat = idxNow
                    continue
                }
                val accent = idxNow % beatsPerBar == 0L
                writeClick(accent)
                lastClickBeat = nextBeatPos
            }
        }
    }

    private fun stopLoop() {
        job?.cancel()
        job = null
        try {
            audioTrack?.pause()
            audioTrack?.flush()
        } catch (_: Exception) {
        }
    }

    private fun writeClick(accent: Boolean) {
        try {
            val track = obtainTrack()
            val click = ClickSynth.click(
                SAMPLE_RATE,
                if (accent) 1800f else 1200f,
                CLICK_MS,
                accent,
            )
            track.write(click, 0, click.size)
        } catch (e: Exception) {
            Log.e(TAG, "click failed", e)
        }
    }

    private fun obtainTrack(): AudioTrack {
        audioTrack?.let { return it }
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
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
            .setBufferSizeInBytes(maxOf(minBuf * 2, SAMPLE_RATE / 4)) // >= 250 ms
            .build()
        track.play()
        audioTrack = track
        return track
    }

    /** Releases the native track. */
    fun release() {
        enabled = false
        stopLoop()
        try {
            audioTrack?.release()
        } catch (_: Exception) {
        }
        audioTrack = null
    }
}
