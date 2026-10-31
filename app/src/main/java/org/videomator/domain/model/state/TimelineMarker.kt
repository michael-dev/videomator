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
    val color: Long = 0xFFFFB300,
) : Serializable {
    companion object {
        /** Flag colors cycled when adding markers. */
        val PALETTE = longArrayOf(
            0xFFFFB300.toLong(),  // amber
            0xFFE53935.toLong(),  // red
            0xFF4CAF50.toLong(),  // green
            0xFF2196F3.toLong(),  // blue
            0xFF9C27B0.toLong(),  // purple
            0xFFFF9800.toLong(),  // orange
        )
    }
}
