package com.fiik.EditFlows.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioMathTest {
    @Test
    fun `middle cut keeps source ranges on both sides`() {
        val track = AudioTrack(
            uri = "content://audio/1",
            name = "música.mp3",
            startMs = 0L,
            segments = listOf(AudioSegment(0L, 10_000L)),
            sourceDurationMs = 10_000L,
            volume = 1f
        )

        val cut = track.removeRange(3_000L, 6_000L)

        assertEquals(
            listOf(AudioSegment(0L, 3_000L), AudioSegment(6_000L, 4_000L)),
            cut.segments
        )
        assertEquals(7_000L, cut.durationMs)
    }

    @Test
    fun `source position maps compressed timeline to original file`() {
        val track = AudioTrack(
            "content://audio/1", "música.mp3", 1_000L,
            listOf(AudioSegment(0L, 3_000L), AudioSegment(6_000L, 4_000L)),
            10_000L, 1f
        )

        assertEquals(0L, track.sourcePositionAt(0L))
        assertEquals(2_000L, track.sourcePositionAt(2_000L))
        assertEquals(6_000L, track.sourcePositionAt(3_000L))
        assertEquals(8_000L, track.sourcePositionAt(5_000L))
        assertEquals(null, track.sourcePositionAt(7_000L))
    }

    @Test
    fun `clamp trims tail to fit project and normalizes volume`() {
        val track = AudioTrack(
            "content://audio/1", "música.mp3", 9_000L,
            listOf(AudioSegment(0L, 10_000L)), 10_000L, 2f
        )

        val clamped = track.clamp(5_000L)

        assertEquals(4_900L, clamped.startMs)
        assertEquals(listOf(AudioSegment(0L, 100L)), clamped.segments)
        assertEquals(1f, clamped.volume, 0f)
    }

    @Test
    fun `trim start can cross segment boundary and preserves right edge`() {
        val track = AudioTrack(
            "content://audio/1", "música.mp3", 0L,
            listOf(AudioSegment(0L, 2_000L), AudioSegment(5_000L, 2_000L)),
            10_000L, 1f
        )

        val trimmed = track.trimStartTo(3_000L)

        assertEquals(3_000L, trimmed.startMs)
        assertEquals(listOf(AudioSegment(6_000L, 1_000L)), trimmed.segments)
        assertEquals(4_000L, trimmed.startMs + trimmed.durationMs)
    }

    @Test
    fun `peaks normalize a full scale sine wave`() {
        val samples = ShortArray(8000) { i ->
            (30000.0 * kotlin.math.sin(2.0 * Math.PI * 440.0 * i / 8000.0)).toInt().toShort()
        }
        val peaks = Waveform.peaks(samples, 10)

        assertEquals(10, peaks.size)
        assertEquals(1f, peaks.maxOrNull()!!, 0.05f)
        assertEquals(true, peaks.all { it in 0f..1f })
    }
}
