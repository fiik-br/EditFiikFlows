package com.fiik.EditFlows.io

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fiik.EditFlows.audio.AudioSegment
import com.fiik.EditFlows.audio.AudioTrack
import com.fiik.EditFlows.model.TextLayer
import com.fiik.EditFlows.grantLegacyStoragePermission
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class VideoExporterAudioTest {

    @Before
    fun grantStoragePermission() {
        grantLegacyStoragePermission()
    }

    @Test
    fun exportsMp4WithAudioTrack() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val id = instrumentation.context.resources.getIdentifier(
            "test_tone",
            "raw",
            instrumentation.context.packageName
        )
        val bytes = instrumentation.context.resources.openRawResource(id).readBytes()
        val audioFile = File(context.filesDir, "video_tone.mp3")
        FileOutputStream(audioFile).use { it.write(bytes) }

        val background = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
        Canvas(background).drawColor(Color.rgb(20, 40, 80))
        val layer = TextLayer.create(1L, 640, 360).copy(text = "Som", endTimeMs = 1000L)
        val audio = AudioTrack(
            uri = Uri.fromFile(audioFile).toString(),
            name = "tom.mp3",
            startMs = 0L,
            segments = listOf(AudioSegment(0L, 500L), AudioSegment(500L, 500L)),
            sourceDurationMs = 1000L,
            volume = 1f
        )
        val prepared = AudioExporter.prepare(context, audio, 1000L)
        val uri = VideoExporter(context).export(
            background = background,
            layers = listOf(layer),
            durationMs = 1000L,
            options = VideoExportOptions(640, 360, 24, 1_200_000),
            audio = prepared
        )
        try {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(context, uri)
            assertEquals(
                "yes",
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
            )
            retriever.release()
        } finally {
            context.contentResolver.delete(uri, null, null)
            background.recycle()
        }
    }
}
