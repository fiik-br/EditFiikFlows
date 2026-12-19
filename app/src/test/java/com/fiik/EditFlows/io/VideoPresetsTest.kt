package com.fiik.EditFlows.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoPresetsTest {
    @Test
    fun originalKeepsSourceDimensionsAndEvenNumbers() {
        assertEquals(1200 to 800, VideoPresets.dimensions(VideoResolution.ORIGINAL, 1200, 800))
        assertEquals(1200 to 800, VideoPresets.dimensions(VideoResolution.ORIGINAL, 1201, 800))
    }

    @Test
    fun presetsUseShortSideAndPreserveOrientation() {
        assertEquals(1920 to 1080, VideoPresets.dimensions(VideoResolution.P1080, 1920, 1080))
        assertEquals(1080 to 1920, VideoPresets.dimensions(VideoResolution.P1080, 1080, 1920))
        assertEquals(1280 to 720, VideoPresets.dimensions(VideoResolution.P720, 1920, 1080))
    }

    @Test
    fun veryWideImagesRespectEncoderLimit() {
        val (width, height) = VideoPresets.dimensions(VideoResolution.P1080, 8000, 1000)
        assertEquals(4096, width)
        assertEquals(0, height % 2)
    }

    @Test
    fun higherQualityAndFpsIncreaseBitrate() {
        val low = VideoPresets.options(
            VideoResolution.P720, 30, VideoQuality.LOW, 1920, 1080
        )
        val high = VideoPresets.options(
            VideoResolution.P720, 30, VideoQuality.HIGH, 1920, 1080
        )
        val highFps = VideoPresets.options(
            VideoResolution.P720, 60, VideoQuality.HIGH, 1920, 1080
        )
        assertTrue(low.bitrate < high.bitrate)
        assertTrue(high.bitrate < highFps.bitrate)
        assertEquals(1280, high.width)
        assertEquals(720, high.height)
    }
}
