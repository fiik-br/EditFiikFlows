package com.fiik.EditFlows.ui

import android.net.Uri
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.fiik.EditFlows.MainActivity
import com.fiik.EditFlows.R
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class EffectsFlowTest {
    @Test
    fun addTypewriterEffectFromUi() {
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
                activity.findViewById<View>(R.id.effectsTabButton).performClick()
                activity.findViewById<View>(R.id.effectTypewriterButton).performClick()
            }
            instrumentation.waitForIdleSync()
            assertTrue(
                "Linha do efeito não apareceu",
                device.wait(
                    Until.hasObject(
                        By.text(instrumentation.targetContext.getString(R.string.effect_typewriter))
                    ),
                    4000
                )
            )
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
