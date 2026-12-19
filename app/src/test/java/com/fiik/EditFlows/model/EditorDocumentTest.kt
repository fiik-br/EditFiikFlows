package com.fiik.EditFlows.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorDocumentTest {
    private fun documentWithTwoLayers(): EditorDocument {
        return EditorDocument().apply {
            resetImage(1000, 500)
            addLayer()
            addLayer()
        }
    }

    @Test(expected = IllegalStateException::class)
    fun `add layer requires imported image`() {
        EditorDocument().addLayer()
    }

    @Test
    fun `new layers receive stable ids and latest is selected`() {
        val document = documentWithTwoLayers()
        assertEquals(listOf(1L, 2L), document.layers.map { it.id })
        assertEquals(2L, document.selectedId)
    }

    @Test
    fun `blank rename preserves previous name`() {
        val document = documentWithTwoLayers()
        assertFalse(document.rename(1L, "  "))
        assertEquals("Texto 1", document.layers.first().name)
    }

    @Test
    fun `duplicate copies style but creates identity and offset`() {
        val document = documentWithTwoLayers()
        val original = document.layers.first().copy(rotationY = 35f, text = "Original")
        document.update(original.id) { original }
        val copy = document.duplicate(original.id)!!

        assertEquals(3L, copy.id)
        assertEquals("Original", copy.text)
        assertEquals(35f, copy.rotationY, 0f)
        assertEquals(original.xPx + 30f, copy.xPx, 0f)
        assertEquals(original.yPx + 15f, copy.yPx, 0f)
        assertEquals(3L, document.selectedId)
        assertEquals(listOf(1L, 3L, 2L), document.layers.map { it.id })
    }

    @Test
    fun `deleting selected layer selects its neighbor`() {
        val document = documentWithTwoLayers()
        assertTrue(document.delete(1L))
        assertEquals(listOf(2L), document.layers.map { it.id })
        assertEquals(2L, document.selectedId)
        assertTrue(document.delete(2L))
        assertNull(document.selectedId)
    }

    @Test
    fun `move changes real stacking order and respects limits`() {
        val document = documentWithTwoLayers()
        assertTrue(document.move(1L, towardTop = true))
        assertEquals(listOf(2L, 1L), document.layers.map { it.id })
        assertFalse(document.move(1L, towardTop = true))
        assertTrue(document.move(1L, towardTop = false))
        assertEquals(listOf(1L, 2L), document.layers.map { it.id })
    }

    @Test
    fun `hidden layer remains available for timeline selection`() {
        val document = documentWithTwoLayers()
        assertTrue(document.setVisible(1L, false))
        assertFalse(document.layers.first().visible)
        assertTrue(document.select(1L))
        assertEquals(1L, document.selectedId)
    }

    @Test
    fun `update preserves identity and snapshot is stable`() {
        val document = documentWithTwoLayers()
        val snapshot = document.snapshot()
        document.update(1L) { it.copy(id = 99L, rotationX = 200f) }
        assertEquals(1L, document.layers.first().id)
        assertEquals(80f, document.layers.first().rotationX, 0f)
        assertEquals(0f, snapshot.first().rotationX, 0f)
    }

    @Test
    fun `clear selection does not remove layers`() {
        val document = documentWithTwoLayers()
        document.clearSelection()
        assertNull(document.selectedId)
        assertEquals(2, document.layers.size)
    }

    @Test
    fun `duration clamps clips and keyframes`() {
        val document = documentWithTwoLayers()
        assertTrue(document.addKeyframe(1L, 4000L) != null)

        assertTrue(document.setDuration(2000L))
        assertEquals(2000L, document.durationMs)
        assertEquals(2000L, document.layers.first().endTimeMs)
        assertEquals(2000L, document.layers.first().keyframes.first().timeMs)
        assertFalse(document.setDuration(2000L))
    }

    @Test
    fun `clip edits respect minimum length and project bounds`() {
        val document = documentWithTwoLayers()
        assertEquals(10_000L, document.durationMs)
        val clipped = document.updateClip(1L, 9000L, 100L)!!

        assertEquals(9_000L, clipped.startTimeMs)
        assertEquals(9_200L, clipped.endTimeMs)
        assertNull(document.updateClip(99L, 0L, 1000L))
    }

    @Test
    fun `keyframes can be added and removed by instant`() {
        val document = documentWithTwoLayers()
        assertTrue(document.addKeyframe(2L, 2500L) != null)
        assertTrue(document.hasKeyframe(2L, 2500L))
        assertTrue(document.removeKeyframe(2L, 2500L))
        assertFalse(document.hasKeyframe(2L, 2500L))
    }

    @Test
    fun `set duration works without image`() {
        val document = EditorDocument()
        assertTrue(document.setDuration(30_000L))
        assertEquals(30_000L, document.durationMs)
        assertFalse(document.setDuration(30_000L))
    }

    @Test
    fun `reset image preserves duration and clears layers`() {
        val document = documentWithTwoLayers()
        document.setDuration(20_000L)
        document.resetImage(640, 480)
        assertEquals(20_000L, document.durationMs)
        assertTrue(document.layers.isEmpty())
        assertEquals(20_000L, document.addLayer().endTimeMs)
    }
}
