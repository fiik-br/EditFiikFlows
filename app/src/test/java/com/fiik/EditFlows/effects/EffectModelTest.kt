package com.fiik.EditFlows.effects

import com.fiik.EditFlows.model.EditorDocument
import com.fiik.EditFlows.model.TextLayer
import org.junit.Assert.assertEquals
import org.junit.Test

class EffectModelTest {
    @Test
    fun `sanitize clamps effect inside clip`() {
        val effect = TextEffect(1L, EffectType.TYPEWRITER, 9000L, 9000L)
        val layer = TextLayer.create(1L, 1000, 500)
            .copy(effects = listOf(effect))
            .sanitized(1000, 500, 5000L)

        assertEquals(4900L, layer.effects.single().startMs)
        assertEquals(100L, layer.effects.single().durationMs)
    }

    @Test
    fun `duplicate copies effects with new layer id`() {
        val document = EditorDocument().apply {
            resetImage(1000, 500)
            addLayer()
            addEffect(1L, EffectType.FADE_IN, 1000L, 1000L)
        }
        val copy = document.duplicate(1L)!!

        assertEquals(1, copy.effects.size)
        assertEquals(EffectType.FADE_IN, copy.effects.first().type)
        assertEquals(1000L, copy.effects.first().durationMs)
    }

    @Test
    fun `updateEffect replaces only the chosen id`() {
        val document = EditorDocument().apply { resetImage(1000, 500); addLayer() }
        document.addEffect(1L, EffectType.TYPEWRITER, 0L, 1000L)
        document.addEffect(1L, EffectType.BOUNCE, 2000L, 500L)
        val first = document.layer(1L)!!.effects.first()

        document.updateEffect(1L, first.id) { it.copy(durationMs = 1500L) }
        val effects = document.layer(1L)!!.effects

        assertEquals(1500L, effects.first { it.id == first.id }.durationMs)
        assertEquals(500L, effects.last().durationMs)
    }
}
