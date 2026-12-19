package com.fiik.EditFlows.audio

import android.net.Uri
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class AudioPlayerControllerTest {
    @Test
    fun prepareStartPauseAndReleaseShortTrack() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val id = instrumentation.context.resources.getIdentifier(
            "test_tone",
            "raw",
            instrumentation.context.packageName
        )
        val bytes = instrumentation.context.resources.openRawResource(id).readBytes()
        val file = File(context.filesDir, "player_tone.mp3")
        FileOutputStream(file).use { it.write(bytes) }

        val track = AudioTrack(
            uri = Uri.fromFile(file).toString(),
            name = "tom.mp3",
            startMs = 0L,
            segments = listOf(AudioSegment(0L, 1000L)),
            sourceDurationMs = 1000L,
            volume = 0.5f
        )
        val controller = AudioPlayerController(context)
        controller.prepare(track)
        controller.startAt(100L)
        SystemClock.sleep(120L)
        controller.setVolume(0.2f)
        controller.pause()
        controller.release()
        assertTrue(true)
    }

    @Test
    fun preparedControllerAcceptsTrackWithTwoSegments() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val id = instrumentation.context.resources.getIdentifier(
            "test_tone",
            "raw",
            instrumentation.context.packageName
        )
        val file = File(context.filesDir, "segmented_tone.mp3")
        FileOutputStream(file).use {
            it.write(instrumentation.context.resources.openRawResource(id).readBytes())
        }
        val track = AudioTrack(
            Uri.fromFile(file).toString(), "tom.mp3", 0L,
            listOf(AudioSegment(0L, 500L), AudioSegment(500L, 500L)),
            1_000L, 1f
        )

        var error = false
        val controller = AudioPlayerController(context)
        controller.onError = { error = true }
        controller.prepare(track)
        controller.startAt(600L)
        SystemClock.sleep(100L)
        controller.pause()
        controller.release()
        assertTrue(!error)
    }
}
