package com.fiik.EditFlows.render

import android.graphics.Camera
import android.graphics.Matrix
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fiik.EditFlows.model.TextLayer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TextRendererTest {
    @Test
    fun oversizedTextIsRejectedBeforeBitmapAllocation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val renderer = TextRenderer(context)
        try {
            val layer = TextLayer.create(1L, 1000, 500).copy(
                text = "Linha\n".repeat(100),
                textSizePx = 1000f
            )
            assertThrows(RasterLimitException::class.java) { renderer.geometry(layer) }
        } finally {
            renderer.close()
        }
    }

    @Test
    fun perspectiveDistanceUsesSourceImagePixels() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val renderer = TextRenderer(context)
        try {
            val layer = TextLayer.create(1L, 1000, 500).copy(
                text = "3D",
                rotationX = 12f,
                rotationY = 32f,
                rotationZ = 8f,
                depthPx = 40f,
                perspectivePx = 500f
            )
            val camera = Camera()
            camera.setLocation(0f, 0f, -500f / 72f)
            camera.translate(0f, 0f, 40f)
            camera.rotateX(12f)
            camera.rotateY(32f)
            camera.rotateZ(8f)
            val expected = Matrix()
            camera.getMatrix(expected)

            val geometry = renderer.geometry(layer)
            expected.preScale(1f, 1f)
            expected.preTranslate(
                -geometry.localBounds.width() / 2f,
                -geometry.localBounds.height() / 2f
            )
            expected.postTranslate(layer.xPx, layer.yPx)
            val expectedValues = FloatArray(9)
            val actualValues = FloatArray(9)
            expected.getValues(expectedValues)
            geometry.matrix.getValues(actualValues)

            assertArrayEquals(expectedValues, actualValues, 0.001f)
        } finally {
            renderer.close()
        }
    }
}
