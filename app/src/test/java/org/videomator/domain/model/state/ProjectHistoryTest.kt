package org.videomator.domain.model.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.videomator.domain.model.audio.Project

/**
 * Unit tests for [ProjectHistory] (undo/redo stack of project snapshots).
 */
class ProjectHistoryTest {

    private fun project(name: String) = Project(name = name)

    @Test
    fun `new history cannot undo or redo`() {
        val h = ProjectHistory()
        assertFalse(h.canUndo)
        assertFalse(h.canRedo)
        assertNull(h.undo(project("a")))
        assertNull(h.redo(project("a")))
    }

    @Test
    fun `record then undo returns the recorded state`() {
        val h = ProjectHistory()
        val first = project("first")
        val second = project("second")
        h.record(first)
        assertTrue(h.canUndo)
        assertEquals(first, h.undo(second))
        assertFalse(h.canUndo)
        assertTrue(h.canRedo)
    }

    @Test
    fun `redo reapplies the state undone`() {
        val h = ProjectHistory()
        val first = project("first")
        val second = project("second")
        h.record(first)
        val undone = h.undo(second)!!
        val redone = h.redo(undone)!!
        assertEquals(second, redone)
        assertTrue(h.canUndo)
        assertFalse(h.canRedo)
    }

    @Test
    fun `new record clears the redo stack`() {
        val h = ProjectHistory()
        val a = project("a")
        val b = project("b")
        val c = project("c")
        h.record(a)
        h.undo(b) // redo stack: [b]
        assertTrue(h.canRedo)
        h.record(b) // branches: redo stack must be cleared
        assertFalse(h.canRedo)
        assertEquals(b, h.undo(c))
    }

    @Test
    fun `undo chain walks back through all recorded states`() {
        val h = ProjectHistory()
        val states = (1..5).map { project("p$it") }
        var current = states[0]
        for (next in states.drop(1)) {
            h.record(current)
            current = next
        }
        assertEquals(4, h.undoDepth)
        repeat(4) { expected ->
            val restored = h.undo(current)!!
            assertEquals(states[3 - expected], restored)
            current = restored
        }
        assertFalse(h.canUndo)
        assertNull(h.undo(current))
    }

    @Test
    fun `stack is capped at maxSize`() {
        val h = ProjectHistory(maxSize = 3)
        var current = project("p0")
        for (i in 1..10) {
            h.record(current)
            current = project("p$i")
        }
        assertEquals(3, h.undoDepth)
        // The oldest snapshots were evicted: undo only reaches p7..p9
        var restored = h.undo(current)!!
        assertEquals("p9", restored.name)
        restored = h.undo(restored)!!
        assertEquals("p8", restored.name)
        restored = h.undo(restored)!!
        assertEquals("p7", restored.name)
        assertNull(h.undo(restored))
    }

    @Test
    fun `clear drops both stacks`() {
        val h = ProjectHistory()
        val a = project("a")
        val b = project("b")
        h.record(a)
        h.undo(b)
        h.clear()
        assertFalse(h.canUndo)
        assertFalse(h.canRedo)
        assertEquals(0, h.undoDepth)
        assertEquals(0, h.redoDepth)
    }

    @Test
    fun `redo keeps the undo stack consistent for repeated undo-redo cycles`() {
        val h = ProjectHistory()
        val a = project("a")
        val b = project("b")
        h.record(a)
        var cur: Project = b
        repeat(3) {
            cur = h.undo(cur)!!
            cur = h.redo(cur)!!
        }
        assertEquals(b, cur)
        assertTrue(h.canUndo)
        assertFalse(h.canRedo)
    }
}
