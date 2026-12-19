package com.fiik.EditFlows.ui

import android.graphics.BitmapFactory
import android.net.Uri
import android.view.View
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fiik.EditFlows.MainActivity
import com.fiik.EditFlows.R
import com.fiik.EditFlows.color.ColorHex
import com.fiik.EditFlows.ui.EditorView
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Conta-gotas no palco: tocar no centro do EditorView escreve a cor do pixel
 * no campo hex da ferramenta de estilo do texto selecionado.
 */
@RunWith(AndroidJUnit4::class)
class ColorPixelTest {
    @Test
    fun tappingCenterOfPreviewAppliesPixelColorToSelectedLayer() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            var imageUri: Uri? = null
            scenario.onActivity { activity ->
                imageUri = importTestImage(activity, instrumentation.context)
            }
            waitForImage(scenario, imageUri!!)
            scenario.onActivity { activity ->
                activity.findViewById<View>(R.id.addTextButton).performClick()
                activity.findViewById<View>(R.id.styleTabButton).performClick()
            }
            instrumentation.waitForIdleSync()

            val expected = centerColor(instrumentation.context)

            // Um layer deve estar selecionado para que o hex seja o dele
            repeat(30) {
                var selected = false
                scenario.onActivity { activity ->
                    selected = activity.findViewById<View>(R.id.keyframeButton).isEnabled
                }
                if (selected) return@repeat
                Thread.sleep(200)
            }
            instrumentation.waitForIdleSync()

            scenario.onActivity { activity ->
                val editorView = activity.findViewById<EditorView>(R.id.editorView)
                editorView.eyedropperActive = true
                val center = android.graphics.Point(editorView.width / 2, editorView.height / 2)
                editorView.onTouchEvent(android.view.MotionEvent.obtain(
                    0, 0, android.view.MotionEvent.ACTION_DOWN, center.x.toFloat(), center.y.toFloat(), 0))
                editorView.onTouchEvent(android.view.MotionEvent.obtain(
                    0, 10, android.view.MotionEvent.ACTION_UP, center.x.toFloat(), center.y.toFloat(), 0))
            }
            instrumentation.waitForIdleSync()

            // Polla o hex: o texto atual do campo deve ser a cor capturada
            val expectedHex = ColorHex.format(expected)
            var hex = ""
            repeat(30) {
                scenario.onActivity { activity -> hex = activity.findViewById<EditText>(R.id.colorInput).text.toString() }
                if (hex == expectedHex) return
                Thread.sleep(200)
            }
            assertEquals("Hex não mostra a cor capturada", expectedHex, hex)
        } finally {
            scenario.close()
        }
    }

    private fun centerColor(context: android.content.Context): Int {
        val resourceId = context.resources.getIdentifier("test_image", "raw", context.packageName)
        val bitmap = context.resources.openRawResource(resourceId)
            .use { BitmapFactory.decodeStream(it) }
        requireNotNull(bitmap) { "Fixture test_image não decodificou" }
        return bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
    }

    private fun importTestImage(activity: MainActivity, context: android.content.Context): Uri {
        val resourceId = context.resources.getIdentifier("test_image", "raw", context.packageName)
        val bytes = context.resources.openRawResource(resourceId).readBytes()
        val file = File(activity.filesDir, "test_image.png")
        FileOutputStream(file).use { it.write(bytes) }
        val uri = Uri.fromFile(file)
        activity.importImage(uri)
        return uri
    }

    private fun waitForImage(scenario: ActivityScenario<MainActivity>, uri: Uri) {
        repeat(3) { attempt ->
            if (attempt > 0) scenario.onActivity { it.importImage(uri) }
            repeat(60) {
                var ready = false
                scenario.onActivity { activity ->
                    ready = activity.findViewById<View>(R.id.addTextButton).isEnabled
                }
                if (ready) return
                Thread.sleep(250)
            }
        }
        fail("Importação não habilitou textos")
    }
}
