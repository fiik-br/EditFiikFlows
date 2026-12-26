package com.fiik.EditFlows

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class EditorViewModelPersistenceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun waitUntil(timeoutMs: Long = 8_000L, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(20)
        }
        assertTrue("Tempo esgotado aguardando condição", condition())
    }

    @Test
    fun backgroundMaskAndLayersSurviveReopen() {
        val app = instrumentation.targetContext.applicationContext as Application
        val first = EditorViewModel(app)
        val data = first.store.create("Persistência")
        instrumentation.runOnMainSync { first.openProject(data.id) }
        waitUntil { first.state.value?.projectReady == true }

        instrumentation.runOnMainSync {
            val bitmap = Bitmap.createBitmap(96, 64, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).drawColor(Color.rgb(30, 90, 150))
            first.setImage(Uri.parse("file:///bg.png"), bitmap)
            first.addText()
            val mask = first.ensureMask()!!
            Canvas(mask).drawRect(0f, 0f, 40f, 64f, android.graphics.Paint().apply { color = Color.WHITE })
            first.setMaskEffectEnabled(true)
            first.onMaskStrokeFinished()
            first.saveNow(force = true)
        }
        waitUntil {
            first.state.value?.saveState?.status == R.string.save_status_saved &&
                first.store.load(data.id)?.image != null
        }

        val saved = first.store.load(data.id)!!
        assertNotNull(saved.image)
        assertTrue(File(File(first.store.root, data.id), saved.image!!.file).isFile)
        assertTrue(File(File(first.store.root, data.id), "mask.png").isFile)

        val second = EditorViewModel(app)
        instrumentation.runOnMainSync { second.openProject(data.id) }
        waitUntil { second.state.value?.projectReady == true }

        val state = second.state.value!!
        assertTrue(state.hasImage)
        assertEquals(96, second.imageWidth)
        assertEquals(64, second.imageHeight)
        assertEquals(1, state.layers.size)
        assertNotNull(second.background)
        assertNotNull(second.mask)
        assertEquals(255, Color.alpha(second.mask!!.getPixel(10, 32)))
        assertEquals(0, Color.alpha(second.mask!!.getPixel(80, 32)))
        assertEquals(true, state.maskEffectEnabled)

        first.store.delete(data.id)
    }
}
