package org.videomator.domain.model.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OutputSizeTest {

    private fun res(w: Int, h: Int) = VideoResolution(w, h)

    @Test
    fun `fixed formats use the tier as short edge`() {
        assertEquals(res(1920, 1080), OutputSize.compute(AspectRatio.LANDSCAPE_16_9, 1080, 0, 0))
        assertEquals(res(1080, 1920), OutputSize.compute(AspectRatio.PORTRAIT_9_16, 1080, 0, 0))
        assertEquals(res(720, 1280), OutputSize.compute(AspectRatio.PORTRAIT_9_16, 720, 0, 0))
        assertEquals(res(1080, 1080), OutputSize.compute(AspectRatio.SQUARE_1_1, 1080, 0, 0))
        assertEquals(res(3840, 2160), OutputSize.compute(AspectRatio.LANDSCAPE_16_9, 2160, 0, 0))
        assertEquals(res(1440, 2560), OutputSize.compute(AspectRatio.PORTRAIT_9_16, 1440, 0, 0))
    }

    @Test
    fun `fixed format without tier defaults to 1080p and ignores the clip`() {
        assertEquals(res(1080, 1920), OutputSize.compute(AspectRatio.PORTRAIT_9_16, null, 1920, 1080))
    }

    @Test
    fun `auto without tier keeps the clip shape capped at 1920`() {
        assertEquals(res(1920, 1080), OutputSize.compute(AspectRatio.AUTO, null, 3840, 2160))
        assertEquals(res(1080, 1920), OutputSize.compute(AspectRatio.AUTO, null, 2160, 3840))
        assertEquals(res(640, 480), OutputSize.compute(AspectRatio.AUTO, null, 640, 480))
    }

    @Test
    fun `auto with tier scales the short edge`() {
        assertEquals(res(1920, 1080), OutputSize.compute(AspectRatio.AUTO, 1080, 1280, 720))
        assertEquals(res(720, 1280), OutputSize.compute(AspectRatio.AUTO, 720, 1080, 1920))
        assertEquals(res(1440, 1080), OutputSize.compute(AspectRatio.AUTO, 1080, 640, 480))
    }

    @Test
    fun `auto with unknown clip size uses the 720p default`() {
        assertEquals(res(1280, 720), OutputSize.compute(AspectRatio.AUTO, null, 0, 0))
    }

    @Test
    fun `sizes are always even`() {
        val r = OutputSize.compute(AspectRatio.AUTO, null, 1001, 777)
        assertEquals(0, r.width % 2)
        assertEquals(0, r.height % 2)
    }

    @Test
    fun `short edge of stored landscape presets`() {
        assertEquals(1080, OutputSize.shortEdgeOf(VideoResolution.HD_1080))
        assertEquals(720, OutputSize.shortEdgeOf(res(720, 1280)))
        assertNull(OutputSize.shortEdgeOf(null))
    }

    @Test
    fun `fallbacks keep the shape and step down tiers`() {
        val list = OutputSize.fallbacks(res(1080, 1920))
        assertEquals(res(1080, 1920), list[0])
        assertEquals(res(720, 1280), list[1])
        assertEquals(res(480, 852), list[2])
    }

    @Test
    fun `fitRect pillarboxes portrait content in landscape frame`() {
        val r = OutputSize.fitRect(1080, 1920, 1920, 1080)
        assertEquals(1080, r.height)
        assertEquals(606, r.width) // 1080*1080/1920 = 607.5 -> 607 -> even 606
        assertEquals(656, r.left)
        assertEquals(0, r.top)
    }

    @Test
    fun `fitRect letterboxes landscape content in portrait frame`() {
        val r = OutputSize.fitRect(1920, 1080, 1080, 1920)
        assertEquals(FitRect(0, 656, 1080, 606), r)
    }

    @Test
    fun `fitRect uses the full frame for the same shape`() {
        assertEquals(FitRect(0, 0, 1920, 1080), OutputSize.fitRect(1280, 720, 1920, 1080))
        // Near-equal shape (rounding) is treated as full frame
        assertEquals(FitRect(0, 0, 1920, 1080), OutputSize.fitRect(1920, 1082, 1920, 1080))
    }
}
