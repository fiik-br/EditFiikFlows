package com.fiik.EditFlows.io

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ProjectStoreTest {
    @Test
    fun `saveBackgroundAndThumbAndLoadBackground`() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = ProjectStore(context)
        val data = store.create("Com imagem")
        val bitmap = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        val media = store.saveBackground(data.id, bitmap)

        assertTrue(media.file.isNotEmpty())
        assertEquals(400, media.width)
        assertEquals(300, media.height)
        assertTrue(File(File(store.root, data.id), media.file).isFile)
        val thumb = File(File(store.root, data.id), "thumb.jpg")
        assertTrue(thumb.isFile)

        val loaded = store.loadBackground(data.copy(image = media))
        assertEquals(400, loaded?.width)
        assertEquals(300, loaded?.height)
    }

    @Test
    fun `copyAudioWithUriStreamsToAudioFile`() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = ProjectStore(context)
        val data = store.create("Áudio")
        val out = File(context.filesDir, "test_audio.mp3")
        out.writeBytes(byteArrayOf(1, 2, 3, 4))
        val uri = android.net.Uri.fromFile(out)

        val saved = store.copyAudio(data.id, uri)
        assertTrue(saved != null && saved.exists() && saved.length() == 4L)
    }

    @Test
    fun saveMaskLoadMaskAndDeleteMask() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = ProjectStore(context)
        val data = store.create("Com mascara")

        val mask = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(mask)
        val paint = Paint().apply { color = Color.WHITE }
        canvas.drawCircle(200f, 150f, 50f, paint)

        val media = store.saveMask(data.id, mask)
        assertEquals("mask.png", media.file)
        assertEquals(400, media.width)
        assertEquals(300, media.height)
        assertTrue(File(File(store.root, data.id), "mask.png").isFile)

        val loaded = store.loadMask(data.copy(mask = media))
        assertEquals(400, loaded?.width)
        assertEquals(300, loaded?.height)
        assertEquals(0xFFFFFFFF.toInt(), loaded?.getPixel(200, 150))
        assertEquals(0x00000000, loaded?.getPixel(5, 5))

        store.deleteMask(data.id)
        assertNull(store.loadMask(data.copy(mask = media)))
    }
}
