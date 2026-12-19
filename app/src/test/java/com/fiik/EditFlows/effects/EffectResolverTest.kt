package com.fiik.EditFlows.effects

import com.fiik.EditFlows.model.TextLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectResolverTest {
    private fun layerWith(vararg effects: TextEffect) = TextLayer.create(1L, 1000, 500)
        .copy(text = "ABCDE", effects = effects.toList())

    @Test
    fun `typewriter reveals characters and hides cursor at the end`() {
        val effect = TextEffect(1L, EffectType.TYPEWRITER, 1000L, 1000L)
        val layer = layerWith(effect)

        assertEquals("▌", EffectResolver.resolve(layer, 1000L, 500f).text)
        assertEquals("AB", EffectResolver.resolve(layer, 1400L, 500f).text.removeSuffix("▌"))
        assertEquals("ABCDE", EffectResolver.resolve(layer, 2000L, 500f).text)
    }

    @Test
    fun `typewriter outside effect time is empty before and complete after`() {
        val effect = TextEffect(1L, EffectType.TYPEWRITER, 1000L, 1000L)
        val layer = layerWith(effect)
        assertEquals(0, EffectResolver.resolve(layer, 999L, 500f).text.length)
        assertEquals("ABCDE", EffectResolver.resolve(layer, 5000L, 500f).text)
    }

    @Test
    fun `fade in and fade out compose multiplicatively`() {
        val layer = layerWith(
            TextEffect(1L, EffectType.FADE_IN, 0L, 1000L),
            TextEffect(2L, EffectType.FADE_OUT, 1000L, 1000L)
        )
        assertEquals(0.5f, EffectResolver.resolve(layer, 500L, 500f).opacityMultiplier, 0.01f)
        assertEquals(1f, EffectResolver.resolve(layer, 1000L, 500f).opacityMultiplier, 0.01f)
        assertEquals(0.5f, EffectResolver.resolve(layer, 1500L, 500f).opacityMultiplier, 0.01f)
        assertEquals(0f, EffectResolver.resolve(layer, 2000L, 500f).opacityMultiplier, 0.01f)
    }

    @Test
    fun `appear keeps text hidden until start`() {
        val layer = layerWith(TextEffect(1L, EffectType.APPEAR, 2000L, 500L))
        assertEquals(0f, EffectResolver.resolve(layer, 1999L, 500f).opacityMultiplier, 0f)
        assertEquals(1f, EffectResolver.resolve(layer, 2000L, 500f).opacityMultiplier, 0f)
    }

    @Test
    fun `slide zoom and bounce return to neutral after the effect`() {
        val layer = layerWith(
            TextEffect(1L, EffectType.SLIDE_IN, 0L, 1000L),
            TextEffect(2L, EffectType.ZOOM_POP, 0L, 1000L),
            TextEffect(3L, EffectType.BOUNCE, 0L, 1000L)
        )
        val middle = EffectResolver.resolve(layer, 500L, 500f)
        assertTrue(middle.xOffsetPx < 0f)
        assertTrue(middle.scaleMultiplier > 0.6f)
        val end = EffectResolver.resolve(layer, 1000L, 500f)
        assertEquals(0f, end.xOffsetPx, 0.001f)
        assertEquals(0f, end.yOffsetPx, 0.001f)
        assertEquals(1f, end.scaleMultiplier, 0.001f)
    }

    @Test
    fun `last typewriter wins and disabled effects are ignored`() {
        val layer = layerWith(
            TextEffect(1L, EffectType.TYPEWRITER, 0L, 1000L),
            TextEffect(2L, EffectType.TYPEWRITER, 0L, 1000L, enabled = false)
        )
        assertEquals("AB", EffectResolver.resolve(layer, 400L, 500f).text.removeSuffix("▌"))
    }
}
