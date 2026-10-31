package org.videomator.data.engine.playback

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Basic DSP utilities for real-time audio processing.
 *
 * Implements:
 * - linear [resample] (changes pitch and duration together, varispeed);
 * - SOLA-based [timeStretch] (changes duration preserving pitch);
 * - [pitchShift] combining the two (changes pitch preserving duration).
 */
object SolaProcessor {

    /**
     * Shifts the pitch of the given interleaved PCM by [semitones] while
     * keeping the original duration.
     *
     * Internally: resample by f = 2^(semitones/12) (pitch and duration change)
     * followed by a time-stretch by f (duration restored, pitch untouched).
     */
    fun pitchShift(pcm: ShortArray, channels: Int, semitones: Float): ShortArray {
        val f = 2f.pow(semitones / 12f)
        if (f == 1.0f || pcm.isEmpty()) return pcm
        val resampled = resample(pcm, channels, f)
        return timeStretch(resampled, channels, f)
    }

    /**
     * Linear resampling: output frame i = input frame i * f, with linear
     * interpolation applied **per channel**.
     *
     * With f > 1 the output is shorter and pitch is higher (varispeed up);
     * with f < 1 the output is longer and pitch is lower.
     *
     * IMPORTANT: this function is frame-aware. Passing an interleaved stereo
     * array with channels=2 resamples each channel independently; feeding the
     * interleaved array as a flat stream would scramble left/right channels.
     *
     * @param pcm Interleaved input PCM
     * @param channels Channel count of [pcm]
     * @param f Input frames consumed per output frame
     */
    fun resample(pcm: ShortArray, channels: Int, f: Float): ShortArray {
        if (f == 1.0f || pcm.isEmpty()) return pcm
        val n = pcm.size / channels
        val outFrames = (n / f).toInt().coerceAtLeast(1)
        val out = ShortArray(outFrames * channels)
        var pos = 0f
        for (i in 0 until outFrames) {
            val i0 = pos.toInt()
            if (i0 >= n - 1) {
                for (c in 0 until channels) {
                    out[i * channels + c] = pcm[(n - 1) * channels + c]
                }
                pos = (n - 1).toFloat()
                continue
            }
            val frac = pos - i0
            for (c in 0 until channels) {
                val s0 = pcm[i0 * channels + c].toInt()
                val s1 = pcm[(i0 + 1) * channels + c].toInt()
                out[i * channels + c] = (s0 + (s1 - s0) * frac).toInt().toShort()
            }
            pos += f
        }
        return out
    }

    /**
     * SOLA (Synchronized Overlap-Add) time stretching.
     *
     * Quality notes (v0.5.0): the best overlap displacement is found with a
     * **normalized cross-correlation** search (energy-normalized, so quiet
     * matches are not preferred over loud ones) over a wider, finer range, and
     * the crossfade uses a smooth monotonic raised-cosine window instead of a
     * linear ramp — fewer clicks on complex material, pitch still preserved.
     *
     * @param pcm Interleaved input PCM
     * @param channels Channel count of [pcm]
     * @param s Stretch factor: s > 1 makes the output longer, s < 1 shorter.
     *          Pitch is preserved.
     */
    fun timeStretch(pcm: ShortArray, channels: Int, s: Float): ShortArray {
        if (s == 1.0f || pcm.size < 4096 * channels) return pcm
        val ch = channels
        val window = 1024 * ch
        val overlap = window / 2
        val outHop = window - overlap
        val inHop = (outHop / s).roundToInt().coerceIn(ch, window / 2)
        val search = 512 * ch
        val searchStep = 2 * ch
        val corrStep = 2 * ch
        val n = pcm.size
        val maxOut = (n * s).toInt() + 4 * window
        val out = ShortArray(maxOut)
        var filled = 0
        var inPos = 0

        while (inPos + window + search + ch < n && filled + window < maxOut) {
            if (filled == 0) {
                pcm.copyInto(out, 0, inPos, inPos + window)
                filled = window
            } else {
                // Best displacement by normalized squared error (0 = perfect
                // match, ~2 = uncorrelated) between the output tail and the
                // candidate segment, computed on the first channel.
                var bestD = 0
                var bestScore = Double.MAX_VALUE
                val refStart = filled - overlap
                var d = 0
                while (d <= search) {
                    var diffSq = 0.0
                    var eA = 0.0
                    var eB = 0.0
                    var k = 0
                    while (k < overlap) {
                        val a = out[refStart + k].toDouble()
                        val b = pcm[inPos + d + k].toDouble()
                        val diff = a - b
                        diffSq += diff * diff
                        eA += a * a
                        eB += b * b
                        k += corrStep
                    }
                    val score = diffSq / (kotlin.math.sqrt(eA * eB) + 1.0)
                    if (score < bestScore) {
                        bestScore = score
                        bestD = d
                    }
                    d += searchStep
                }
                val segStart = inPos + bestD
                // Smooth monotonic raised-cosine crossfade over the overlap
                // region (0 at the start, 1 at the end: the regions tile the
                // output with hop == overlap, so the window must be monotonic).
                var k = 0
                while (k < overlap) {
                    val w = 0.5 * (1.0 - kotlin.math.cos(Math.PI * k / overlap))
                    for (c in 0 until ch) {
                        val idx = refStart + k + c
                        val a = out[idx].toInt()
                        val b = pcm[segStart + k + c].toInt()
                        out[idx] = (a * (1.0 - w) + b * w).toInt().toShort()
                    }
                    k += ch
                }
                // Copy the non-overlapping tail of the segment
                if (filled < maxOut) {
                    val segEnd = minOf(segStart + window, n)
                    val len = segEnd - (segStart + overlap)
                    if (len > 0 && filled + len <= maxOut) {
                        pcm.copyInto(out, filled, segStart + overlap, segEnd)
                        filled += len
                    }
                }
            }
            inPos += inHop
        }
        return out.copyOf(filled)
    }
}
