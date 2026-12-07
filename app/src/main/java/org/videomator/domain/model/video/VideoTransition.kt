package org.videomator.domain.model.video

import org.videomator.domain.model.audio.Project
import org.videomator.domain.model.audio.TrackClip
import java.io.Serializable
import kotlin.math.abs

/** Kind of transition between two neighbouring base-track clips. */
enum class TransitionType {
    /** Picture and sound of the two clips blend into each other. */
    CROSSFADE,

    /** The first clip fades to black (and silence), the second fades in from black. */
    DIP_TO_BLACK,
}

/**
 * Transition stored on the **outgoing** clip ([VideoClip.transitionOut]):
 * it applies at the cut to the next clip on the same (base) track.
 *
 * ## Timing
 * A transition never moves clips and never changes the project duration.
 * The transition window is centred on the cut:
 * `[cut - half, cut + half)` with `half = durationMs / 2`, shortened so that
 * it covers at most half of either clip.
 *
 * - [TransitionType.DIP_TO_BLACK]: the outgoing clip fades to black during
 *   the first half, the incoming clip fades in from black during the second.
 * - [TransitionType.CROSSFADE]: both clips are visible during the whole
 *   window. The outgoing clip keeps playing after the cut and the incoming
 *   clip starts playing before the cut, using the source material beyond
 *   their trims ("handles") when there is any; without handles the last /
 *   first frame is held. The incoming clip's weight rises linearly from 0
 *   to 1 across the window.
 *
 * Audio follows the same window: for a crossfade the soundtracks overlap and
 * fade over each other (extended into the handles where available), for a
 * dip to black they fade out and in around the cut.
 */
data class VideoTransition(
    val type: TransitionType = TransitionType.CROSSFADE,
    val durationMs: Long = DEFAULT_DURATION_MS,
) : Serializable {
    companion object {
        const val DEFAULT_DURATION_MS = 1000L

        /** Durations offered in the UI. */
        val DURATIONS_MS = listOf(500L, 1000L, 2000L)

        /** Clips closer than this are considered adjacent (cut, no gap). */
        const val CUT_TOLERANCE_MS = 5L
    }
}

/**
 * A transition resolved against the current timeline: the two clips, the cut
 * position and the effective half length of the window.
 */
data class ResolvedTransition(
    val from: VideoClip,
    val to: VideoClip,
    val type: TransitionType,
    val cutMs: Long,
    val halfMs: Long,
) {
    val startMs: Long get() = cutMs - halfMs
    val endMs: Long get() = cutMs + halfMs

    /** True when timeline time [tMs] lies inside the transition window. */
    fun contains(tMs: Long): Boolean = halfMs > 0 && tMs >= startMs && tMs < endMs

    /** Weight of the incoming clip at [tMs] (0 at the window start, 1 at its end). */
    fun progressAt(tMs: Long): Float {
        if (halfMs <= 0) return if (tMs < cutMs) 0f else 1f
        return ((tMs - startMs).toFloat() / (2f * halfMs)).coerceIn(0f, 1f)
    }

    /**
     * Brightness gain for [TransitionType.DIP_TO_BLACK] at [tMs]: 1 at the
     * window edges, 0 exactly at the cut.
     */
    fun dipGainAt(tMs: Long): Float {
        if (halfMs <= 0) return 1f
        return (abs(tMs - cutMs).toFloat() / halfMs).coerceIn(0f, 1f)
    }
}

/** Pure timeline logic for clip transitions (unit-tested, no Android deps). */
object VideoTransitions {

    /** The clip directly following [clipId] on [track] without a gap, or null. */
    fun nextAdjacent(track: VideoTrack, clipId: String): VideoClip? {
        val sorted = track.clips.sortedBy { it.offsetMs }
        val idx = sorted.indexOfFirst { it.id == clipId }
        if (idx < 0) return null
        val clip = sorted[idx]
        val next = sorted.getOrNull(idx + 1) ?: return null
        return if (abs(next.offsetMs - clip.timelineEndMs) <= VideoTransition.CUT_TOLERANCE_MS) next else null
    }

    /** True when [clipId] has an adjacent next clip, i.e. a transition can be set. */
    fun canHaveTransition(track: VideoTrack, clipId: String): Boolean =
        !track.isOverlay && nextAdjacent(track, clipId) != null

    /**
     * All effective transitions of [track]. Transitions whose clip is no
     * longer followed directly by another clip (moved, deleted, gap) are
     * ignored — they become active again once the clips touch.
     */
    fun resolve(track: VideoTrack): List<ResolvedTransition> {
        if (track.isOverlay) return emptyList()
        val sorted = track.clips.sortedBy { it.offsetMs }
        val out = ArrayList<ResolvedTransition>()
        for (i in 0 until sorted.size - 1) {
            val a = sorted[i]
            val t = a.transitionOut ?: continue
            val b = sorted[i + 1]
            if (abs(b.offsetMs - a.timelineEndMs) > VideoTransition.CUT_TOLERANCE_MS) continue
            val half = minOf(
                t.durationMs.coerceAtLeast(0L) / 2,
                a.timelineDurationMs / 2,
                b.timelineDurationMs / 2,
            )
            if (half <= 0L) continue
            out.add(ResolvedTransition(a, b, t.type, b.offsetMs, half))
        }
        return out
    }

    /** The transition whose window contains [tMs], or null. */
    fun activeAt(track: VideoTrack?, tMs: Long): ResolvedTransition? {
        if (track == null || track.isMuted) return null
        return resolve(track).firstOrNull { it.contains(tMs) }
    }

    /**
     * Source position of [clip] at timeline time [tMs], also outside the
     * clip's own timeline range: before the start / after the end it reads
     * into the trimmed-away source material, clamped to the source bounds.
     */
    fun sourceTimeMs(clip: VideoClip, tMs: Long): Long {
        val src = clip.startTrimMs + ((tMs - clip.offsetMs) * clip.speed).toLong()
        val maxMs = (clip.durationMs - 1L).coerceAtLeast(0L)
        return src.coerceIn(0L, maxMs)
    }

    /**
     * Fade envelope of [clip] (its own fade in/out) at [tMs], with the
     * position clamped into the clip so that frames read beyond the clip's
     * edges during a crossfade keep the edge value.
     */
    fun clipFadeGainAt(clip: VideoClip, tMs: Long): Float {
        val total = clip.timelineDurationMs
        val rel = (tMs - clip.offsetMs).coerceIn(0L, (total - 1L).coerceAtLeast(0L))
        return clip.fadeGainAt(rel, total)
    }

    // ------------------------------------------------------------------
    // Audio
    // ------------------------------------------------------------------

    /** How a clip's soundtrack is changed by the transitions on both of its sides. */
    data class AudioEdges(
        val inHalfMs: Long = 0L,
        val inCrossfade: Boolean = false,
        val outHalfMs: Long = 0L,
        val outCrossfade: Boolean = false,
    )

    /**
     * Per video clip id: the audio changes caused by transitions on the base
     * track. Keyed by video clip id, which is both the id of
     * [VideoClip.asAudioClip] and the [TrackClip.linkedVideoClipId] of a
     * linked audio layer.
     */
    fun audioPlan(project: Project): Map<String, AudioEdges> {
        val base = project.baseVideoTrack ?: return emptyMap()
        val resolved = resolve(base)
        if (resolved.isEmpty()) return emptyMap()
        val plan = HashMap<String, AudioEdges>()
        for (rt in resolved) {
            val cross = rt.type == TransitionType.CROSSFADE
            plan[rt.from.id] = (plan[rt.from.id] ?: AudioEdges())
                .copy(outHalfMs = rt.halfMs, outCrossfade = cross)
            plan[rt.to.id] = (plan[rt.to.id] ?: AudioEdges())
                .copy(inHalfMs = rt.halfMs, inCrossfade = cross)
        }
        return plan
    }

    /**
     * Applies the transition edges to one audio clip (a video soundtrack or
     * its linked audio layer):
     * - crossfade: the clip is extended into its handles by up to `half`
     *   on that side and faded over `half + extension`, so two neighbouring
     *   soundtracks overlap and fade across each other;
     * - dip to black: the clip is faded over `half` at that side.
     * Existing longer fades are kept.
     */
    fun applyAudioEdges(clip: TrackClip, edges: AudioEdges): TrackClip {
        if (edges.inHalfMs <= 0L && edges.outHalfMs <= 0L) return clip
        val speed = clip.speed.coerceAtLeast(0.05f)
        val srcEnd = if (clip.endTrimMs > clip.startTrimMs) clip.endTrimMs else clip.durationMs

        var extStart = 0L
        var fadeIn = clip.fadeInMs
        if (edges.inHalfMs > 0L) {
            if (edges.inCrossfade) {
                val handle = (clip.startTrimMs / speed).toLong().coerceAtLeast(0L)
                extStart = minOf(edges.inHalfMs, handle, clip.offsetMs.coerceAtLeast(0L))
            }
            fadeIn = maxOf(fadeIn, edges.inHalfMs + extStart)
        }

        var extEnd = 0L
        var fadeOut = clip.fadeOutMs
        if (edges.outHalfMs > 0L) {
            if (edges.outCrossfade) {
                val handle = ((clip.durationMs - srcEnd) / speed).toLong().coerceAtLeast(0L)
                extEnd = minOf(edges.outHalfMs, handle)
            }
            fadeOut = maxOf(fadeOut, edges.outHalfMs + extEnd)
        }

        val newStartTrim = (clip.startTrimMs - (extStart * speed).toLong()).coerceAtLeast(0L)
        val newEndTrim = (srcEnd + (extEnd * speed).toLong()).coerceAtMost(clip.durationMs)
        return clip.copy(
            offsetMs = clip.offsetMs - extStart,
            startTrimMs = newStartTrim,
            endTrimMs = newEndTrim,
            fadeInMs = fadeIn,
            fadeOutMs = fadeOut,
        )
    }

    /** [applyAudioEdges] for a clip, looked up in [plan] by its video clip id. */
    fun adjustAudio(clip: TrackClip, videoClipId: String?, plan: Map<String, AudioEdges>): TrackClip {
        if (videoClipId == null || plan.isEmpty()) return clip
        val edges = plan[videoClipId] ?: return clip
        return applyAudioEdges(clip, edges)
    }
}
