package com.fiik.EditFlows.io

import com.fiik.EditFlows.audio.AudioMixer
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioMixerTest {
    @Test
    fun `resample duplicates mono to stereo and applies volume`() {
        val source = ShortArray(8000) { 1000 }
        val result = AudioMixer.resampleAndMix(source, 8000, 1, 44100, 2, 0.5f)
        assertEquals(44100 * 2, result.size)
        assertEquals(500, result[0].toInt())
        assertEquals(result[0], result[1])
    }

    @Test
    fun `resample scales time correctly`() {
        val source = ShortArray(8000) { if (it < 4000) 1000 else -1000 }
        val result = AudioMixer.resampleAndMix(source, 8000, 1, 44100, 2, 1f)
        assert(result[0] > 0)
        assert(result[22050 * 2] < 0)
    }
}
