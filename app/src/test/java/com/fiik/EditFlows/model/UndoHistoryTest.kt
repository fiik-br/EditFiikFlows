package com.fiik.EditFlows.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UndoHistoryTest {
    @Test
    fun `undoAndRedoWalkThroughRecordedStates`() {
        val history = UndoHistory<Int>()
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)

        history.record(1)
        history.record(2)
        assertEquals(2, history.undo(3))
        assertEquals(1, history.undo(2))
        assertNull(history.undo(1))
        assertEquals(2, history.redo(1))
        assertEquals(3, history.redo(2))
        assertNull(history.redo(3))
    }

    @Test
    fun `newEditClearsRedoStack`() {
        val history = UndoHistory<Int>()
        history.record(1)
        assertEquals(1, history.undo(2))
        assertTrue(history.canRedo)
        history.record(5)
        assertFalse(history.canRedo)
        assertNull(history.redo(6))
    }

    @Test
    fun `oldestStatesAreDroppedAtLimit`() {
        val history = UndoHistory<Int>(limit = 3)
        history.record(0)
        history.record(1)
        history.record(2)
        history.record(3)
        assertEquals(3, history.undoSize)
        assertEquals(3, history.undo(4))
        assertEquals(2, history.undo(3))
        assertEquals(1, history.undo(2))
        assertNull(history.undo(1))
    }

    @Test
    fun `clearResetsBothStacks`() {
        val history = UndoHistory<String>()
        history.record("a")
        history.undo("b")
        history.clear()
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
    }
}
