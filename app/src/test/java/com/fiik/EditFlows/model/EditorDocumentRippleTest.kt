package com.fiik.EditFlows.model

import com.fiik.EditFlows.audio.AudioSegment
import com.fiik.EditFlows.audio.AudioTrack
import com.fiik.EditFlows.effects.EffectType
import com.fiik.EditFlows.effects.TextEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorDocumentRippleTest {
    private fun document(): EditorDocument = EditorDocument().apply { resetImage(1000, 500) }

    private fun documentWithAudio(): EditorDocument = document().apply {
        setDuration(10_000L)
        setAudio(
            AudioTrack(
                "content://audio/1", "música", 0L,
                listOf(AudioSegment(0L, 10_000L)), 10_000L, 1f
            )
        )
    }

    @Test
    fun `adding longer audio expands project duration`() {
        val doc = document()
        val track = AudioTrack(
            "content://audio/1", "música", 0L,
            listOf(AudioSegment(0L, 180_000L)), 180_000L, 1f
        )

        doc.setAudio(track)

        assertEquals(180_000L, doc.durationMs)
        assertEquals(180_000L, doc.audio?.durationMs)
    }

    @Test
    fun `audio longer than sixty minutes expands only to the cap`() {
        val doc = document()
        val track = AudioTrack(
            "content://audio/1", "música", 0L,
            listOf(AudioSegment(0L, 4_000_000L)), 4_000_000L, 1f
        )

        doc.setAudio(track)

        assertEquals(3_600_000L, doc.durationMs)
        assertEquals(3_600_000L, doc.audio?.durationMs)
    }

    @Test
    fun `ripple shifts later layer and removes audio range`() {
        val doc = documentWithAudio()
        val layer = doc.addLayer()
        doc.update(layer.id) {
            it.copy(startTimeMs = 5_000L, endTimeMs = 8_000L)
        }

        assertTrue(doc.rippleDelete(2_000L, 4_000L))

        assertEquals(8_000L, doc.durationMs)
        assertEquals(3_000L, doc.layer(layer.id)?.startTimeMs)
        assertEquals(6_000L, doc.layer(layer.id)?.endTimeMs)
        assertEquals(
            listOf(AudioSegment(0L, 2_000L), AudioSegment(4_000L, 6_000L)),
            doc.audio?.segments
        )
    }

    @Test
    fun `ripple splits crossing layer and shifts its keyframes`() {
        val doc = documentWithAudio()
        val original = doc.addLayer()
        doc.update(original.id) {
            it.copy(
                startTimeMs = 1_000L,
                endTimeMs = 9_000L,
                keyframes = listOf(
                    LayerKeyframe(500L, 1f, 1f, 1f, 0f, 0f, 0f, 0f, 1f),
                    LayerKeyframe(3_000L, 2f, 2f, 1f, 0f, 0f, 0f, 0f, 1f),
                    LayerKeyframe(7_000L, 3f, 3f, 1f, 0f, 0f, 0f, 0f, 1f)
                )
            )
        }

        assertTrue(doc.rippleDelete(2_000L, 4_000L))

        val layers = doc.layers.sortedBy { it.startTimeMs }
        assertEquals(2, layers.size)
        assertEquals(original.id, layers[0].id)
        assertEquals(1_000L, layers[0].startTimeMs)
        assertEquals(2_000L, layers[0].endTimeMs)
        assertEquals(1, layers[0].keyframes.size)
        assertEquals(2_000L, layers[1].startTimeMs)
        assertEquals(7_000L, layers[1].endTimeMs)
        assertEquals(5_000L, layers[1].keyframes.single().timeMs)
    }

    @Test
    fun `ripple removes layer fully inside cut`() {
        val doc = documentWithAudio()
        val layer = doc.addLayer()
        doc.update(layer.id) {
            it.copy(startTimeMs = 2_500L, endTimeMs = 3_500L)
        }

        assertTrue(doc.rippleDelete(2_000L, 4_000L))

        assertTrue(doc.layers.isEmpty())
    }

    @Test
    fun `crossing effect is clipped and recreated on later part`() {
        val doc = documentWithAudio()
        val layer = doc.addLayer()
        doc.update(layer.id) {
            it.copy(
                startTimeMs = 1_000L,
                endTimeMs = 9_000L,
                effects = listOf(TextEffect(1L, EffectType.FADE_IN, 1_500L, 3_000L))
            )
        }

        assertTrue(doc.rippleDelete(2_000L, 4_000L))

        val layers = doc.layers.sortedBy { it.startTimeMs }
        assertEquals(500L, layers[0].effects.single().durationMs)
        assertEquals(2_000L, layers[1].effects.single().startMs)
        assertEquals(500L, layers[1].effects.single().durationMs)
    }

    @Test
    fun `invalid ripple does not modify document`() {
        val doc = documentWithAudio()
        val before = doc.durationMs
        assertFalse(doc.rippleDelete(500L, 500L))
        assertFalse(doc.rippleDelete(0L, before))
        assertEquals(before, doc.durationMs)
    }
}
