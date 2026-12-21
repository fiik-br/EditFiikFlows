package com.fiik.EditFlows.io

import com.fiik.EditFlows.audio.AudioSegment
import com.fiik.EditFlows.effects.EffectType
import com.fiik.EditFlows.effects.TextEffect
import com.fiik.EditFlows.model.LayerKeyframe
import com.fiik.EditFlows.model.LayerTextAlign
import com.fiik.EditFlows.model.TextLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectCodecTest {
    private fun sampleLayer(): TextLayer = TextLayer(
        id = 7,
        name = "Title",
        text = "Olá",
        fontFamily = "roboto",
        textSizePx = 42f,
        color = -1,
        alignment = LayerTextAlign.RIGHT,
        bold = true,
        italic = false,
        outlineWidthPx = 3f,
        outlineColor = -16777216,
        shadow = true,
        opacity = 0.8f,
        letterSpacingEm = 0.15f,
        xPx = 120f,
        yPx = 240f,
        scale = 1.5f,
        rotationX = 10f,
        rotationY = -20f,
        rotationZ = 30f,
        depthPx = 5f,
        perspectivePx = 800f,
        startTimeMs = 1_000,
        endTimeMs = 9_000,
        visible = false,
        keyframes = listOf(
            LayerKeyframe(2_000, 130f, 250f, 1.5f, 10f, -20f, 30f, 5f, 0.9f)
        ),
        effects = listOf(TextEffect(3, EffectType.TYPEWRITER, 2_000, 3_000))
    )

    private fun sampleData(): ProjectData = ProjectData(
        id = "uuid-1",
        name = "Vídeo 1",
        createdAt = 100,
        updatedAt = 200,
        durationMs = 10_000,
        playheadMs = 1_000,
        selectedId = 7,
        image = ProjectMedia("background.jpg", "foto.jpg", 1_920, 1_080),
        audio = ProjectAudio(
            "audio.mp3",
            "música",
            0,
            listOf(AudioSegment(0, 5_000), AudioSegment(5_000, 5_000)),
            10_000,
            0.7f,
            listOf(0.1f, 0.8f)
        ),
        layers = listOf(sampleLayer()),
        mask = ProjectMedia("mask.png", null, 1_920, 1_080),
        maskEffectEnabled = true
    )

    @Test
    fun `roundtrip preserves project data`() {
        val data = sampleData()
        val restored = ProjectCodec.fromJson("uuid-1", ProjectCodec.toJson(data))
        assertEquals(data, restored)
    }

    @Test
    fun `invalid json returns null`() {
        assertNull(ProjectCodec.fromJson("x", "{ not valid json"))
        assertNull(ProjectCodec.summaryFromJson("x", "not json"))
    }

    @Test
    fun `layers are restored with keyframes and effects`() {
        val restored = ProjectCodec.fromJson("id", ProjectCodec.toJson(sampleData()))!!
        val layer = restored.layers.single()
        assertEquals(LayerTextAlign.RIGHT, layer.alignment)
        assertEquals(0.8f, layer.opacity, 0.0001f)
        assertEquals(LayerKeyframe(2_000, 130f, 250f, 1.5f, 10f, -20f, 30f, 5f, 0.9f), layer.keyframes.single())
        assertEquals(TextEffect(3, EffectType.TYPEWRITER, 2_000, 3_000), layer.effects.single())
    }

    @Test
    fun `summary reads name duration and image flag`() {
        val summary = ProjectCodec.summaryFromJson("uuid-1", ProjectCodec.toJson(sampleData()))!!
        assertEquals("Vídeo 1", summary.name)
        assertEquals(10_000L, summary.durationMs)
        assertTrue(summary.hasImage)
    }

    @Test
    fun `summary tolerates missing optional fields`() {
        val summary = ProjectCodec.summaryFromJson("x", """{"name": "Solo"}""")!!
        assertEquals("Solo", summary.name)
        assertFalse(summary.hasImage)
        assertEquals(0L, summary.updatedAt)
    }

    @Test
    fun `missing mask fields default to null and false`() {
        val restored = ProjectCodec.fromJson(
            "x",
            """{"name": "Sem mascara", "durationMs": 5000}"""
        )!!
        assertNull(restored.mask)
        assertFalse(restored.maskEffectEnabled)
    }

    @Test
    fun `mask roundtrips with effect flag`() {
        val data = sampleData().copy(
            mask = ProjectMedia("mask.png", null, 800, 600),
            maskEffectEnabled = true
        )
        val restored = ProjectCodec.fromJson(data.id, ProjectCodec.toJson(data))!!
        assertEquals(ProjectMedia("mask.png", null, 800, 600), restored.mask)
        assertTrue(restored.maskEffectEnabled)
    }
}
