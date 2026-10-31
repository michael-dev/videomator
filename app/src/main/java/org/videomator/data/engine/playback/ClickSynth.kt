package org.videomator.data.engine.playback

import kotlin.math.exp
import kotlin.math.sin

/**
 * Synthesizes metronome click impulses as interleaved stereo 16-bit PCM.
 *
 * Pure JVM (no Android APIs) so the click shape can be unit-tested.
 */
object ClickSynth {

    /**
     * Generates one click: a sine burst with exponential decay.
     *
     * @param sampleRate Sample rate in Hz
     * @param freqHz Sine frequency (accent clicks are pitched higher)
     * @param durationMs Click length in milliseconds
     * @param accent True for the accented (downbeat) click: louder
     * @return Interleaved stereo PCM, `frames * 2` samples
     */
    fun click(sampleRate: Int, freqHz: Float, durationMs: Int, accent: Boolean): ShortArray {
        val frames = (sampleRate * durationMs / 1000).coerceAtLeast(1)
        val out = ShortArray(frames * 2)
        val amp = if (accent) 0.9f else 0.55f
        // Exponential decay: fast attack, natural falloff within the click
        val decay = 8.0 / (durationMs / 1000.0).coerceAtLeast(0.001)
        for (f in 0 until frames) {
            val t = f.toFloat() / sampleRate
            val env = exp(-decay * t).toFloat()
            val v = (amp * env * sin(2.0 * Math.PI * freqHz * t) * Short.MAX_VALUE)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
            out[f * 2] = v
            out[f * 2 + 1] = v
        }
        return out
    }
}
