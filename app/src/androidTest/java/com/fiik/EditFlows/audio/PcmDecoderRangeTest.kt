package com.fiik.EditFlows.audio

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class PcmDecoderRangeTest {
    @Test
    fun rangeDecodeReturnsOnlyRequestedInterval() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val id = instrumentation.context.resources.getIdentifier(
            "test_tone", "raw", instrumentation.context.packageName
        )
        val file = File(context.filesDir, "range_tone.mp3")
        FileOutputStream(file).use {
            it.write(instrumentation.context.resources.openRawResource(id).readBytes())
        }
        val uri = Uri.fromFile(file)

        val decoded = PcmDecoder.decode(context, uri, 200L, 600L)

        assertTrue(decoded.samples.isNotEmpty())
        val frames = decoded.samples.size / decoded.channels
        val expectedFrames = decoded.sampleRate * 2 / 5
        val tolerance = decoded.sampleRate / 10
        assertTrue(
            "Frames: $frames, expected near $expectedFrames",
            abs(frames - expectedFrames) < tolerance
        )
    }

    @Test
    fun fullDecodeReturnsWholeFile() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val id = instrumentation.context.resources.getIdentifier(
            "test_tone", "raw", instrumentation.context.packageName
        )
        val file = File(context.filesDir, "full_tone.mp3")
        FileOutputStream(file).use {
            it.write(instrumentation.context.resources.openRawResource(id).readBytes())
        }

        val decoded = PcmDecoder.decode(context, Uri.fromFile(file))

        val frames = decoded.samples.size / decoded.channels
        val expectedFrames = decoded.sampleRate
        assertTrue(
            "Frames: $frames, expected near $expectedFrames",
            abs(frames - expectedFrames) < decoded.sampleRate / 10
        )
    }
}
