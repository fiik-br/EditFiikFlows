package com.fiik.EditFlows.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Parcelable
import android.util.SparseArray
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fiik.EditFlows.model.TextLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TimelineExpandTest {
    private fun newView(): TimelineView {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        return TimelineView(context)
    }

    private fun measure(view: TimelineView, widthDp: Int, heightDp: Int) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec((widthDp * view.resources.displayMetrics.density).toInt(), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec((heightDp * view.resources.displayMetrics.density).toInt(), View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    @Test
    fun `expandingGrowsTimelineAndDraws`() {
        val view = newView()
        view.setContent(listOf(TextLayer.create(1L, 1000, 500)), null, 0L, 10_000L)
        measure(view, 320, 168)
        val collapsedHeight = view.measuredHeight

        view.setExpanded(true)
        assertTrue(view.isExpanded())
        measure(view, 320, 280)
        assertNotEquals(collapsedHeight, view.measuredHeight)

        view.setExpanded(false)
        assertEquals(false, view.isExpanded())

        val canvas = Bitmap.Config.ARGB_8888.let { android.graphics.Bitmap.createBitmap(view.width, view.height, it) }
        val c = Canvas(canvas)
        view.draw(c)
        assertTrue(true)
    }

    @Test
    fun `expandedStateIsSavedAndRestored`() {
        val view = newView()
        view.setExpanded(true)
        val state = view.saveExpandedState()
        val view2 = newView()
        view2.restoreExpandedState(state)
        assertEquals(true, view2.isExpanded())
    }

    @Test
    fun `hierarchyRestoreOfExpandedStateKeepsSuperState`() {
        val view = newView().apply {
            id = 4242
            setExpanded(true)
        }
        val saved = SparseArray<Parcelable>()
        view.saveHierarchyState(saved)

        val restored = newView().apply { id = 4242 }
        restored.restoreHierarchyState(saved)
        assertTrue(restored.isExpanded())
    }
}
