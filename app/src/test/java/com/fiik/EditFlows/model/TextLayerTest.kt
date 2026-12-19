package com.fiik.EditFlows.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextLayerTest {
    @Test
    fun `new layer is centered and scaled from source image`() {
        val layer = TextLayer.create(7L, 1000, 500)

        assertEquals(7L, layer.id)
        assertEquals("Texto 7", layer.name)
        assertEquals(500f, layer.xPx, 0f)
        assertEquals(250f, layer.yPx, 0f)
        assertEquals(60f, layer.textSizePx, 0f)
        assertEquals(500f, layer.perspectivePx, 0f)
        assertTrue(layer.visible)
    }

    @Test
    fun `sanitize clamps spatial values to independent limits`() {
        val layer = TextLayer.create(1L, 1000, 500).copy(
            rotationX = Float.NaN,
            rotationY = -100f,
            rotationZ = 540f,
            depthPx = -900f,
            perspectivePx = 10f,
            scale = 0f,
            opacity = 2f,
            outlineWidthPx = -4f,
            letterSpacingEm = -5f
        ).sanitized(1000, 500)

        assertEquals(0f, layer.rotationX, 0f)
        assertEquals(-80f, layer.rotationY, 0f)
        assertEquals(180f, layer.rotationZ, 0f)
        assertEquals(-500f, layer.depthPx, 0f)
        assertEquals(125f, layer.perspectivePx, 0f)
        assertEquals(0.1f, layer.scale, 0f)
        assertEquals(1f, layer.opacity, 0f)
        assertEquals(0f, layer.outlineWidthPx, 0f)
        assertEquals(-0.2f, layer.letterSpacingEm, 0f)
    }

    @Test
    fun `outline cannot exceed twenty percent of font size`() {
        val layer = TextLayer.create(1L, 1000, 500).copy(
            textSizePx = 100f,
            outlineWidthPx = 30f
        ).sanitized(1000, 500)

        assertEquals(20f, layer.outlineWidthPx, 0f)
    }

    @Test
    fun `outline limit uses sanitized font size`() {
        val layer = TextLayer.create(1L, 1000, 500).copy(
            textSizePx = Float.NaN,
            outlineWidthPx = 30f
        ).sanitized(1000, 500)

        assertEquals(60f, layer.textSizePx, 0f)
        assertEquals(12f, layer.outlineWidthPx, 0f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `create rejects image without positive dimensions`() {
        TextLayer.create(1L, 0, 500)
    }

    @Test
    fun `resolveAt interpolates position and rotation between keyframes`() {
        val base = TextLayer.create(1L, 1000, 500)
        val animated = base.copy(rotationY = 0f)
            .withKeyframe(0L, base.copy(rotationY = 0f))
            .withKeyframe(1000L, base.copy(rotationY = 80f, xPx = 700f))

        val middle = animated.resolveAt(500L)
        assertEquals(40f, middle.rotationY, 0.001f)
        assertEquals(600f, middle.xPx, 0.001f)
        assertEquals(80f, animated.resolveAt(5000L).rotationY, 0.001f)
    }

    @Test
    fun `withKeyframe replaces the same instant and keeps order`() {
        val base = TextLayer.create(1L, 1000, 500)
        val animated = base
            .withKeyframe(2000L, base.copy(rotationZ = 30f))
            .withKeyframe(500L, base)
            .withKeyframe(2000L, base.copy(rotationZ = 60f))

        assertEquals(listOf(500L, 2000L), animated.keyframes.map { it.timeMs })
        assertEquals(60f, animated.keyframes.last().rotationZ, 0f)
    }

    @Test
    fun `clip visibility depends on time`() {
        val layer = TextLayer.create(1L, 1000, 500)
            .copy(startTimeMs = 1000L, endTimeMs = 3000L)

        assertFalse(layer.isActiveAt(999L))
        assertTrue(layer.isActiveAt(1000L))
        assertTrue(layer.isActiveAt(2999L))
        assertFalse(layer.isActiveAt(3000L))
    }
}
