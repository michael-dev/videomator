package org.videomator.domain.model.state

import org.videomator.domain.model.audio.Project

/**
 * Undo/redo history of immutable [Project] snapshots.
 *
 * The editor model is immutable-by-copy, so a history is just a stack of
 * [Project] references: recording a snapshot is O(1) and cheap. The stack
 * is capped ([maxSize]) so a long editing session cannot grow unbounded.
 *
 * Usage pattern in the ViewModel: before replacing the current project with a
 * new state, call [record] with the current one; [undo]/[redo] swap the
 * current state with the top of the opposite stack.
 */
class ProjectHistory(
    private val maxSize: Int = DEFAULT_MAX_SIZE,
) {
    private val undoStack = ArrayDeque<Project>()
    private val redoStack = ArrayDeque<Project>()

    /** True when there is a previous state to restore. */
    val canUndo: Boolean
        get() = undoStack.isNotEmpty()

    /** True when there is a state to re-apply after an undo. */
    val canRedo: Boolean
        get() = redoStack.isNotEmpty()

    /** Number of undoable states. */
    val undoDepth: Int
        get() = undoStack.size

    /** Number of redoable states. */
    val redoDepth: Int
        get() = redoStack.size

    /**
     * Records [current] as a past state. Any redoable future is discarded
     * (a new edit branches the timeline, like every standard editor).
     */
    fun record(current: Project) {
        undoStack.addLast(current)
        while (undoStack.size > maxSize) {
            undoStack.removeFirst()
        }
        redoStack.clear()
    }

    /**
     * Returns the state to restore on undo, or null when there is none.
     * [current] is pushed onto the redo stack.
     */
    fun undo(current: Project): Project? {
        if (undoStack.isEmpty()) return null
        redoStack.addLast(current)
        return undoStack.removeLast()
    }

    /**
     * Returns the state to re-apply on redo, or null when there is none.
     * [current] is pushed back onto the undo stack.
     */
    fun redo(current: Project): Project? {
        if (redoStack.isEmpty()) return null
        undoStack.addLast(current)
        while (undoStack.size > maxSize) {
            undoStack.removeFirst()
        }
        return redoStack.removeLast()
    }

    /** Drops the whole history (e.g. when a different project is loaded). */
    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    companion object {
        /** Default cap of undoable snapshots (each entry is just a reference). */
        const val DEFAULT_MAX_SIZE = 100
    }
}
