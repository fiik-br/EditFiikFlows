package com.fiik.EditFlows.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fiik.EditFlows.model.EditorDocument
import com.fiik.EditFlows.model.TextLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LongTimelineTest {
    @Test
    fun timelineSupportsOneHourWithZoomAndVisibleWindow() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val view = TimelineView(context)
        val document = EditorDocument().apply { resetImage(1000, 500) }
        assertTrue(document.setDuration(3_600_000L))
        assertEquals(3_600_000L, document.durationMs)

        val layer = TextLayer.create(1L, 1000, 500).copy(
            startTimeMs = 1_000L,
            endTimeMs = 3_600_000L
        )
        view.setContent(listOf(layer), layer.id, 1_000L, document.durationMs)
        view.setAudio(null, emptyList())
        view.fitToScreen(900)
        view.setVisibleWindow(0f, 900f)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(220, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        val bitmap = Bitmap.createBitmap(900, 220, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        assertEquals(900, bitmap.width)

        val before = view.timeToPixel(2_000L)
        view.zoomIn()
        assertTrue(view.timeToPixel(2_000L) > before)
        bitmap.recycle()
    }

    @Test
    fun draggingClipNearPlayheadSnapsExactlyToIt() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val view = TimelineView(context)
        val layer = TextLayer.create(1L, 1000, 500).copy(
            startTimeMs = 1_000L,
            endTimeMs = 3_000L
        )
        view.setContent(listOf(layer), layer.id, 2_000L, 5_000L)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(220, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)

        var snappedStart = -1L
        view.onClipChanged = { _, start, _ -> snappedStart = start }
        val density = context.resources.displayMetrics.density
        val y = 28f * density + 23f * density
        val downX = view.timeToPixel(2_000L)
        val deltaX = view.timeToPixel(1_950L) - view.timeToPixel(1_000L)
        view.onTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, downX, y, 0))
        view.onTouchEvent(
            MotionEvent.obtain(0, 20, MotionEvent.ACTION_MOVE, downX + deltaX, y, 0)
        )
        view.onTouchEvent(
            MotionEvent.obtain(0, 40, MotionEvent.ACTION_UP, downX + deltaX, y, 0)
        )
        assertEquals(2_000L, snappedStart)
    }
}
