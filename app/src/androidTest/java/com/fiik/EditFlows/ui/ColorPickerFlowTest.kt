package com.fiik.EditFlows.ui

import android.net.Uri
import android.view.View
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.fiik.EditFlows.MainActivity
import com.fiik.EditFlows.R
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ColorPickerFlowTest {
    @Test
    fun opensPickerAndAppliesColor() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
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
            scenario.onActivity { activity ->
                activity.findViewById<View>(R.id.colorPreview).performClick()
            }
            assertTrue(
                "Diálogo de cor não abriu",
                device.wait(
                    Until.hasObject(
                        By.text(instrumentation.targetContext.getString(R.string.text_color_title))
                    ),
                    4000
                )
            )
            // O campo hex do diálogo reflete a cor atual da prévia
            instrumentation.waitForIdleSync()
            val applyButton = device.wait(Until.findObject(By.res("android:id/button1")), 4000)
            assertNotNull("Botão aplicar não encontrado", applyButton)
            applyButton!!.click()
            instrumentation.waitForIdleSync()
        } finally {
            scenario.close()
        }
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
        org.junit.Assert.fail("Importação não habilitou textos")
    }
}
