package org.videomator.domain.model.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [TimelineState.gridSizeForZoom]: the snap grid step must
 * follow the zoom so that a grid cell is never narrower than
 * [TimelineState.MIN_GRID_DP] dp on screen.
 */
class AdaptiveGridTest {

    @Test
    fun `zoom 1 picks a sub-second grid`() {
        // step * 120 dp/s * 1 / 1000 >= 40 dp  ->  step >= ~334 ms -> 500 ms
        assertEquals(500L, TimelineState.gridSizeForZoom(1f))
    }

    @Test
    fun `max zoom picks a fine grid`() {
        // step * 120 * 12 / 1000 >= 40 -> step >= ~28 ms -> 50 ms
        assertEquals(50L, TimelineState.gridSizeForZoom(TimelineState.MAX_ZOOM))
    }

    @Test
    fun `min zoom falls back to the coarsest candidate`() {
        assertEquals(
            TimelineState.GRID_CANDIDATES.last(),
            TimelineState.gridSizeForZoom(TimelineState.MIN_ZOOM)
        )
    }

    @Test
    fun `grid step never shrinks when zooming out`() {
        val zooms = listOf(12f, 6f, 3f, 1f, 0.5f, 0.1f, 0.01f, 0.001f)
        val grids = zooms.map { TimelineState.gridSizeForZoom(it) }
        for (i in 1 until grids.size) {
            assertTrue(
                "grid must be non-decreasing when zooming out: $grids",
                grids[i] >= grids[i - 1]
            )
        }
    }

    @Test
    fun `grid cell is at least MIN_GRID_DP wide at the chosen zoom`() {
        for (z in listOf(12f, 2f, 1f, 0.3f, 0.05f, 0.001f)) {
            val step = TimelineState.gridSizeForZoom(z)
            val widthDp = step * TimelineState.BASE_DP_PER_SEC * z / 1000f
            assertTrue("step=$step at zoom=$z is only $widthDp dp", widthDp >= TimelineState.MIN_GRID_DP - 0.001f || step == TimelineState.GRID_CANDIDATES.last())
        }
    }

    @Test
    fun `result is always within the allowed grid bounds`() {
        for (z in listOf(0.001f, 0.01f, 0.1f, 1f, 5f, 12f)) {
            val g = TimelineState.gridSizeForZoom(z)
            assertTrue(g >= TimelineState.MIN_GRID_SIZE)
            assertTrue(g <= TimelineState.MAX_GRID_SIZE)
        }
    }
}
