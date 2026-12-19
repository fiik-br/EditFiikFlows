package com.fiik.EditFlows

import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fiik.EditFlows.audio.AudioSegment
import com.fiik.EditFlows.audio.AudioTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorViewModelRippleTest {
    @Test
    fun rippleDeleteAdjustsPlayheadOnBothSides() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val viewModel = EditorViewModel(context as android.app.Application)
        val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        val instrumentation = InstrumentationRegistry.getInstrumentation()

        instrumentation.runOnMainSync {
            viewModel.setImage(Uri.parse("content://image/1"), bitmap)
            viewModel.setAudio(
                AudioTrack(
                    "content://audio/1", "música", 0L,
                    listOf(AudioSegment(0L, 10_000L)), 10_000L, 1f
                )
            )

            viewModel.setPlayhead(7_000L)
            assertTrue(viewModel.rippleDelete(2_000L, 4_000L))
            assertEquals(5_000L, viewModel.currentPlayheadMs)

            viewModel.setPlayhead(3_000L)
            assertTrue(viewModel.rippleDelete(1_000L, 2_000L))
            assertEquals(2_000L, viewModel.currentPlayheadMs)
        }
        bitmap.recycle()
    }
}
