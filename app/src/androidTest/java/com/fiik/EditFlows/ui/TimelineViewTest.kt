package com.fiik.EditFlows.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fiik.EditFlows.model.TextLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TimelineViewTest {
    @Test
    fun rulerTouchSeeksAndClipsCanBeDragged() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val view = TimelineView(context)
        val layer = TextLayer.create(1L, 1000, 500).copy(
            name = "Título",
            startTimeMs = 1000L,
            endTimeMs = 4000L
        )
        view.setContent(listOf(layer), 1L, 500L, 5000L)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)

        val screenshot = Bitmap.createBitmap(
            view.measuredWidth,
            view.measuredHeight,
            Bitmap.Config.ARGB_8888
        )
        view.draw(Canvas(screenshot))
        assertTrue(screenshot.width > 0)
        screenshot.recycle()

        var seekedTime = -1L
        view.onSeek = { seekedTime = it }
        val rulerX = view.timeToPixel(2000L)
        val ripple = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, rulerX, 4f, 0)
        val upRuler = MotionEvent.obtain(0, 20, MotionEvent.ACTION_UP, rulerX, 4f, 0)
        view.onTouchEvent(ripple)
        view.onTouchEvent(upRuler)
        assertEquals(2000L, seekedTime)

        var changedStart = -1L
        view.onClipChanged = { _, start, _ -> changedStart = start }
        val clipLeft = view.timeToPixel(1000L)
        val clipCenterY = 28f * context.resources.displayMetrics.density +
            23f * context.resources.displayMetrics.density
        val startX = clipLeft + 40f
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, startX, clipCenterY, 0)
        val move = MotionEvent.obtain(0, 30, MotionEvent.ACTION_MOVE, startX + 60f, clipCenterY, 0)
        val up = MotionEvent.obtain(0, 60, MotionEvent.ACTION_UP, startX + 60f, clipCenterY, 0)
        view.onTouchEvent(down)
        view.onTouchEvent(move)
        view.onTouchEvent(up)
        assertTrue("O clipe deveria ter sido movido", changedStart > 1000L)

        ripple.recycle()
        upRuler.recycle()
        down.recycle()
        move.recycle()
        up.recycle()
    }
}
