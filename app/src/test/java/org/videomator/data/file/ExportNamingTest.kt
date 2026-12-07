package org.videomator.data.file

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/** Unit tests for [ExportNaming] (gallery export file names). */
class ExportNamingTest {

    private val date = Calendar.getInstance().apply {
        set(2026, Calendar.DECEMBER, 7, 19, 5, 9)
    }.time

    @Test
    fun `project name and timestamp form the file name`() {
        assertEquals("Klassenfahrt_20261207_190509.mp4", ExportNaming.fileName("Klassenfahrt", "mp4", date))
    }

    @Test
    fun `unsafe characters are replaced`() {
        assertEquals("Bio_ Referat_Teil 2", ExportNaming.sanitize("Bio: Referat/Teil 2"))
    }

    @Test
    fun `blank or null names fall back to video`() {
        assertEquals("video", ExportNaming.sanitize(null))
        assertEquals("video", ExportNaming.sanitize("   "))
        assertEquals("video", ExportNaming.sanitize("..."))
    }

    @Test
    fun `umlauts are kept and whitespace collapsed`() {
        assertEquals("Größe Übung", ExportNaming.sanitize("  Größe   Übung "))
    }

    @Test
    fun `long names are shortened`() {
        assertTrue(ExportNaming.sanitize("a".repeat(200)).length <= 60)
    }

    @Test
    fun `mime types for export formats`() {
        assertEquals("video/mp4", ExportNaming.mimeForExtension("MP4"))
        assertEquals("audio/mp4", ExportNaming.mimeForExtension("m4a"))
        assertEquals("audio/x-wav", ExportNaming.mimeForExtension("wav"))
        assertNull(ExportNaming.mimeForExtension("xyz"))
    }
}
