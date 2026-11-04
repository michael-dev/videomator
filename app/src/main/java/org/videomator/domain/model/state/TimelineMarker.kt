package org.videomator.domain.model.state

import java.io.Serializable
import java.util.UUID

/**
 * A named marker on the project timeline (like the markers of professional
 * NLEs): drawn as a flag on the ruler, tap to seek, long-press to delete.
 *
 * Markers are persisted with the project (undoable add/remove).
 *
 * @property id Unique identifier
 * @property positionMs Position on the timeline in milliseconds
 * @property name Display name (e.g. "M1", "Chorus")
 * @property color Flag color (ARGB)
 */
data class TimelineMarker(
    val id: String = UUID.randomUUID().toString(),
    val positionMs: Long = 0L,
    val name: String = "Marker",
    val color: Long = 0xFF2EC685,
) : Serializable {
    companion object {
        /** Flag colors cycled when adding markers. */
        val PALETTE = longArrayOf(
            0xFF2EC685.toLong(),  // vivid green (logo)
            0xFFE53935.toLong(),  // red
            0xFF2196F3.toLong(),  // blue
            0xFF03A9F4.toLong(),  // light blue
            0xFF00BCD4.toLong(),  // cyan
            0xFF8BC34A.toLong(),  // lime
        )
    }
}
