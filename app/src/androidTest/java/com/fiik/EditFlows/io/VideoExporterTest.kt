package com.fiik.EditFlows.io

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaCodecList
import android.media.MediaMetadataRetriever
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fiik.EditFlows.model.TextLayer
import com.fiik.EditFlows.grantLegacyStoragePermission
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VideoExporterTest {

    @Before
    fun grantStoragePermission() {
        grantLegacyStoragePermission()
    }

    @Test
    fun exportsShortMp4WithRequestedSettings() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(
            "Encoder H.264 indisponível",
            MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.any { codec ->
                codec.isEncoder && codec.supportedTypes.any { it == "video/avc" }
            }
        )

        val background = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
        Canvas(background).drawColor(Color.rgb(30, 60, 110))
        val layer = TextLayer.create(1L, 640, 360).copy(
            text = "Vídeo 3D",
            rotationY = 25f,
            outlineWidthPx = 2f,
            endTimeMs = 800L
        )
        val options = VideoExportOptions(640, 360, 24, 1_200_000)
        var lastProgress = 0f
        val uri = VideoExporter(context).export(
            background = background,
            layers = listOf(layer),
            durationMs = 800L,
            options = options,
            onProgress = { lastProgress = it }
        )
        try {
            assertEquals(1f, lastProgress, 0.001f)
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(context, uri)
            assertEquals(
                "640",
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            )
            assertEquals(
                "360",
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            )
            val duration = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION
            )?.toLong() ?: 0L
            assertTrue("Duração inesperada: $duration", duration in 600L..1200L)
            retriever.release()
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.Video.Media.MIME_TYPE),
                null,
                null,
                null
            )?.use { cursor ->
                assertTrue(cursor.moveToFirst())
                val mime = cursor.getString(0)
                // Alguns MediaProvider antigos (ex.: API 27) catalogam MP4 como video/avc.
                assertTrue(
                    "MIME inesperado: $mime",
                    mime == "video/mp4" || mime == "video/avc"
                )
            }
        } finally {
            context.contentResolver.delete(uri, null, null)
            background.recycle()
        }
    }
}
