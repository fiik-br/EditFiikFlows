package com.fiik.EditFlows.audio

import android.net.Uri
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class AudioPerformanceTest {
    @Test
    fun prepareReturnsImmediatelyAndPeaksDoNotKeepPcm() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val id = instrumentation.context.resources.getIdentifier(
            "test_tone",
            "raw",
            instrumentation.context.packageName
        )
        val bytes = instrumentation.context.resources.openRawResource(id).readBytes()
        val file = File(context.filesDir, "perf_tone.mp3")
        FileOutputStream(file).use { it.write(bytes) }
        val uri = Uri.fromFile(file)
        val track = AudioTrack(
            uri.toString(), "tom.mp3", 0L,
            listOf(AudioSegment(0L, 1000L)), 1000L, 1f
        )

        val started = SystemClock.elapsedRealtime()
        val controller = AudioPlayerController(context)
        controller.prepare(track)
        val elapsed = SystemClock.elapsedRealtime() - started
        assertTrue("prepare bloqueou a UI: ${elapsed}ms", elapsed < 200L)
        controller.release()

        val peaks = PcmDecoder.peaks(context, uri, 160)
        assertEquals(160, peaks.size)
        assertTrue(peaks.all { it in 0f..1f })
    }
}
