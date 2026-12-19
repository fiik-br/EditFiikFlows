package com.fiik.EditFlows.audio

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class PcmDecoderTest {
    @Test
    fun decodesShortMp3ToPcm() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val id = instrumentation.context.resources.getIdentifier(
            "test_tone",
            "raw",
            instrumentation.context.packageName
        )
        val bytes = instrumentation.context.resources.openRawResource(id).readBytes()
        val file = File(context.filesDir, "test_tone.mp3")
        FileOutputStream(file).use { it.write(bytes) }
        val pcm = PcmDecoder.decode(context, Uri.fromFile(file))

        assertTrue(pcm.samples.isNotEmpty())
        assertTrue(pcm.sampleRate > 0)
        assertTrue(pcm.channels >= 1)
    }
}
