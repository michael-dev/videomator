package org.videomator.data.engine.playback

import kotlin.math.abs

/**
 * Downsamples interleaved PCM into a fixed number of normalized peak values
 * (0..1) for drawing waveforms (e.g. the audio import trim dialog).
 */
object WaveformPeaks {

    /**
     * @param pcm Interleaved PCM samples
     * @param channels Number of interleaved channels
     * @param count Number of peak buckets to produce
     */
    fun fromPcm(pcm: ShortArray, channels: Int, count: Int): FloatArray {
        val ch = channels.coerceAtLeast(1)
        val out = FloatArray(count.coerceAtLeast(1))
        val frames = pcm.size / ch
        if (frames == 0) return out
        val per = frames.toFloat() / out.size
        for (i in out.indices) {
            val from = (i * per).toInt()
            val to = ((i + 1) * per).toInt().coerceAtMost(frames).coerceAtLeast(from + 1)
            var peak = 0
            for (f in from until to) {
                for (c in 0 until ch) {
                    val v = abs(pcm[f * ch + c].toInt())
                    if (v > peak) peak = v
                }
            }
            out[i] = peak / 32768f
        }
        return out
    }
}
