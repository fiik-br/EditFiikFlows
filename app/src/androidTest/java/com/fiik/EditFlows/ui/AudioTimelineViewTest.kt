package com.fiik.EditFlows.ui

import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fiik.EditFlows.audio.AudioSegment
import com.fiik.EditFlows.audio.AudioTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AudioTimelineViewTest {
    @Test
    fun audioLaneTouchMovesTrack() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val view = TimelineView(context)
        val audio = AudioTrack(
            "content://a", "a.mp3", 1000L,
            listOf(AudioSegment(0L, 3000L)), 10000L, 1f
        )
        view.setAudio(audio, listOf(0.2f, 0.8f, 0.5f))
        view.setContent(emptyList(), null, 0L, 5000L)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(220, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)

        var result = -1L
        view.onAudioChanged = { track -> result = track.startMs }
        val density = context.resources.displayMetrics.density
        val y = (28f + 9f) * density
        val x = view.timeToPixel(2000L)
        view.onTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0))
        view.onTouchEvent(MotionEvent.obtain(0, 20, MotionEvent.ACTION_MOVE, x + 50f, y, 0))
        view.onTouchEvent(MotionEvent.obtain(0, 40, MotionEvent.ACTION_UP, x + 50f, y, 0))
        assertTrue("A faixa deveria ter sido movida", result > 1000L)
    }

    @Test
    fun selectionModeReportsDraggedAudioRange() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val view = TimelineView(context)
        val audio = AudioTrack(
            "content://a", "a.mp3", 0L,
            listOf(AudioSegment(0L, 5_000L)), 5_000L, 1f
        )
        view.setAudio(audio, listOf(0.2f, 0.8f, 0.5f))
        view.setContent(emptyList(), null, 0L, 5_000L)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(220, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)

        var selectedStart = -1L
        var selectedEnd = -1L
        view.onAudioRangeSelected = { start, end ->
            selectedStart = start
            selectedEnd = end
        }
        view.beginAudioSelection()
        val density = context.resources.displayMetrics.density
        val y = (28f + 9f) * density
        val startX = view.timeToPixel(1_000L)
        val endX = view.timeToPixel(2_500L)
        view.onTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, startX, y, 0))
        view.onTouchEvent(MotionEvent.obtain(0, 20, MotionEvent.ACTION_MOVE, endX, y, 0))
        view.onTouchEvent(MotionEvent.obtain(0, 40, MotionEvent.ACTION_UP, endX, y, 0))

        assertEquals(1_000L, selectedStart)
        assertEquals(2_500L, selectedEnd)
    }
}
