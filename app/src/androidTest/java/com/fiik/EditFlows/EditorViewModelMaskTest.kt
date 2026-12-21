package com.fiik.EditFlows

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorViewModelMaskTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun viewModel(): EditorViewModel {
        val app = instrumentation.targetContext.applicationContext as Application
        return EditorViewModel(app)
    }

    @Test
    fun ensureMaskCreatesImageSizedMask() {
        val vm = viewModel()
        instrumentation.runOnMainSync {
            vm.setImage(Uri.parse("file:///bg.png"), Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888))
            assertNull(vm.mask)
            val mask = vm.ensureMask()
            assertNotNull(mask)
            assertEquals(200, mask?.width)
            assertEquals(100, mask?.height)
            // Chamadas seguintes devolvem a mesma máscara.
            assertEquals(mask, vm.ensureMask())
        }
    }

    @Test
    fun ensureMaskReturnsNullWithoutImage() {
        val vm = viewModel()
        instrumentation.runOnMainSync {
            assertNull(vm.ensureMask())
        }
    }

    @Test
    fun setImageClearsExistingMask() {
        val vm = viewModel()
        instrumentation.runOnMainSync {
            vm.setImage(Uri.parse("file:///bg.png"), Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888))
            vm.ensureMask()
            assertNotNull(vm.mask)
            vm.setImage(Uri.parse("file:///bg2.png"), Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888))
            assertNull(vm.mask)
            assertEquals(false, vm.maskEffectEnabled)
        }
    }

    @Test
    fun setMaskEffectEnabledTogglesStateAndClearMaskResets() {
        val vm = viewModel()
        instrumentation.runOnMainSync {
            vm.setMaskEffectEnabled(true)
            assertEquals(true, vm.state.value?.maskEffectEnabled)
            vm.setMaskEffectEnabled(false)
            assertEquals(false, vm.state.value?.maskEffectEnabled)

            vm.setImage(Uri.parse("file:///bg.png"), Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888))
            vm.ensureMask()
            vm.setMaskEffectEnabled(true)
            vm.clearMask()
            assertNull(vm.mask)
            assertEquals(false, vm.state.value?.maskEffectEnabled)
        }
    }
}
