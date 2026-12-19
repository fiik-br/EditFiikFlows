package com.fiik.EditFlows.effects

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fiik.EditFlows.model.TextLayer
import com.fiik.EditFlows.render.TextRenderer
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EffectRendererTest {
    @Test
    fun layersAtAppliesTypewriterAndFade() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val renderer = TextRenderer(context)
        try {
            val layer = TextLayer.create(1L, 1000, 500).copy(
                text = "Olá mundo",
                effects = listOf(
                    TextEffect(1L, EffectType.TYPEWRITER, 1000L, 1000L),
                    TextEffect(2L, EffectType.FADE_IN, 1000L, 1000L)
                )
            )
            val frame = renderer.layersAt(listOf(layer), 1500L).single()

            assertEquals("Olá ", frame.text.removeSuffix("▌"))
            assertEquals(0.5f, frame.opacity, 0.01f)
        } finally {
            renderer.close()
        }
    }
}
