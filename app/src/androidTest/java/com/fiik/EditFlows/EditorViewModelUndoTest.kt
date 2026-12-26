package com.fiik.EditFlows

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorViewModelUndoTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun viewModel(): EditorViewModel {
        val app = instrumentation.targetContext.applicationContext as Application
        return EditorViewModel(app)
    }

    @Test
    fun undoAndRedoRestoreTextLayersAndMask() {
        val vm = viewModel()
        instrumentation.runOnMainSync {
            vm.setImage(
                Uri.parse("file:///bg.png"),
                Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            )
            assertFalse(vm.state.value!!.canUndo)
            assertFalse(vm.state.value!!.canRedo)

            vm.addText()
            assertEquals(1, vm.state.value!!.layers.size)
            assertTrue(vm.state.value!!.canUndo)

            assertTrue(vm.undo())
            assertTrue(vm.state.value!!.layers.isEmpty())
            assertTrue(vm.state.value!!.canRedo)

            assertTrue(vm.redo())
            assertEquals(1, vm.state.value!!.layers.size)
            assertFalse(vm.state.value!!.canRedo)

            val mask = vm.ensureMask()!!
            assertEquals(0, Color.alpha(mask.getPixel(32, 32)))
            vm.selectAllMask()
            assertEquals(255, Color.alpha(vm.mask!!.getPixel(32, 32)))
            vm.invertMask()
            assertEquals(0, Color.alpha(vm.mask!!.getPixel(32, 32)))
            assertTrue(vm.undo())
            assertEquals(255, Color.alpha(vm.mask!!.getPixel(32, 32)))
            assertTrue(vm.undo())
            assertEquals(0, Color.alpha(vm.mask!!.getPixel(32, 32)))
            assertTrue(vm.redo())
            assertEquals(255, Color.alpha(vm.mask!!.getPixel(32, 32)))
        }
    }

    @Test
    fun featherMaskBlursEdgesAndKeepsSize() {
        val vm = viewModel()
        instrumentation.runOnMainSync {
            vm.setImage(
                Uri.parse("file:///bg.png"),
                Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            )
            val mask = vm.ensureMask()!!
            Canvas(mask).drawRect(0f, 0f, 32f, 64f, Paint().apply { color = Color.WHITE })
            assertEquals(255, Color.alpha(mask.getPixel(16, 32)))
            assertEquals(0, Color.alpha(mask.getPixel(48, 32)))
            vm.featherMask()
            val softened = vm.mask
            assertNotNull(softened)
            assertEquals(64, softened!!.width)
            assertEquals(64, softened.height)
            assertEquals(255, Color.alpha(softened.getPixel(8, 32)))
            assertEquals(0, Color.alpha(softened.getPixel(56, 32)))
            val edge = Color.alpha(softened.getPixel(32, 32))
            assertTrue("Borda deveria ficar semitransparente, alpha=$edge", edge in 1..254)
        }
    }
}
