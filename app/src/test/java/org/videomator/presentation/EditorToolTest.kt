package org.videomator.presentation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorToolTest {

    @Test
    fun `all tools visible when simple mode is off`() {
        EditorTool.values().forEach { assertTrue(it.name, it.isVisible(simpleMode = false)) }
    }

    @Test
    fun `pro tools hidden in simple mode`() {
        listOf(
            EditorTool.METRONOME, EditorTool.AB_LOOP, EditorTool.PITCH,
            EditorTool.FRAME_RATE, EditorTool.EXPORT_QUALITY, EditorTool.SNAP_TOGGLE,
            EditorTool.MARKERS, EditorTool.TEMPO,
        ).forEach { assertFalse(it.name, it.isVisible(simpleMode = true)) }
    }

    @Test
    fun `basic tools stay visible in simple mode`() {
        listOf(
            EditorTool.IMPORT, EditorTool.SPLIT, EditorTool.TRIM, EditorTool.DELETE,
            EditorTool.VOLUME, EditorTool.SPEED, EditorTool.FADES, EditorTool.RECORD,
            EditorTool.UNDO_REDO, EditorTool.EXPORT,
        ).forEach { assertTrue(it.name, it.isVisible(simpleMode = true)) }
    }
}
