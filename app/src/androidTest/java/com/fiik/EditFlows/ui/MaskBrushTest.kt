package com.fiik.EditFlows.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MaskBrushTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)

    // view 400x400, imagem 200x200 → escala 2; centro da tela (200,200) = centro da imagem (100,100).
    private fun layoutView(view: EditorView, size: Int) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, size, size)
    }

    private fun touch(view: EditorView, action: Int, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        view.onTouchEvent(MotionEvent.obtain(t, t + 16, action, x, y, 0))
    }

    private fun blueBackground(): Bitmap {
        val bg = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        Canvas(bg).drawColor(Color.BLUE)
        return bg
    }

    private fun newMask(): Bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)

    @Test
    fun brushPaintsMaskAtCenter() {
        val bg = blueBackground()
        val mask = newMask()
        main {
            val view = EditorView(context)
            view.setContent(bg, emptyList(), null)
            view.setMask(mask, false)
            view.maskBrushActive = true
            view.maskBrushRadiusPx = 20f
            layoutView(view, 400)
            touch(view, MotionEvent.ACTION_DOWN, 200f, 200f)
            touch(view, MotionEvent.ACTION_UP, 200f, 200f)
        }
        assertEquals(0xFFFFFFFF.toInt(), mask.getPixel(100, 100))
        assertEquals(0x00000000, mask.getPixel(5, 5))
    }

    @Test
    fun brushStrokePaintsAlongPath() {
        val bg = blueBackground()
        val mask = newMask()
        main {
            val view = EditorView(context)
            view.setContent(bg, emptyList(), null)
            view.setMask(mask, false)
            view.maskBrushActive = true
            view.maskBrushRadiusPx = 10f
            layoutView(view, 400)
            touch(view, MotionEvent.ACTION_DOWN, 120f, 200f)   // imagem (60,100)
            touch(view, MotionEvent.ACTION_MOVE, 280f, 200f)   // imagem (140,100)
            touch(view, MotionEvent.ACTION_UP, 280f, 200f)
        }
        assertEquals(0xFFFFFFFF.toInt(), mask.getPixel(60, 100))
        assertEquals(0xFFFFFFFF.toInt(), mask.getPixel(140, 100))
    }

    @Test
    fun eraseClearsPaintedArea() {
        val bg = blueBackground()
        val mask = newMask()
        val paint = Paint().apply { color = Color.WHITE }
        Canvas(mask).drawCircle(100f, 100f, 40f, paint)
        assertEquals(0xFFFFFFFF.toInt(), mask.getPixel(100, 100))

        main {
            val view = EditorView(context)
            view.setContent(bg, emptyList(), null)
            view.setMask(mask, false)
            view.maskBrushActive = true
            view.maskBrushRadiusPx = 30f
            view.maskErase = true
            layoutView(view, 400)
            touch(view, MotionEvent.ACTION_DOWN, 200f, 200f)
            touch(view, MotionEvent.ACTION_UP, 200f, 200f)
        }
        assertEquals(0x00000000, mask.getPixel(100, 100))
    }

    @Test
    fun onMaskEditedFiresOnActionUp() {
        val bg = blueBackground()
        val mask = newMask()
        var edited = false
        main {
            val view = EditorView(context)
            view.setContent(bg, emptyList(), null)
            view.setMask(mask, false)
            view.maskBrushActive = true
            view.onMaskEdited = { edited = true }
            layoutView(view, 400)
            touch(view, MotionEvent.ACTION_DOWN, 200f, 200f)
            touch(view, MotionEvent.ACTION_UP, 200f, 200f)
        }
        assertTrue("onMaskEdited deveria disparar no UP", edited)
    }

    @Test
    fun brushInactiveDoesNotPaint() {
        val bg = blueBackground()
        val mask = newMask()
        main {
            val view = EditorView(context)
            view.setContent(bg, emptyList(), null)
            view.setMask(mask, false)
            view.maskBrushActive = false
            layoutView(view, 400)
            touch(view, MotionEvent.ACTION_DOWN, 200f, 200f)
            touch(view, MotionEvent.ACTION_UP, 200f, 200f)
        }
        assertEquals(0x00000000, mask.getPixel(100, 100))
    }
}
