package com.fiik.EditFlows.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.fiik.EditFlows.MainActivity
import com.fiik.EditFlows.R
import com.google.android.material.slider.Slider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class EditorFlowTest {
    @Test
    fun importAddTextAndApplyPerspectiveOnScreen() {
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
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.toolPanel).visibility)
                val slider = activity.findViewById<Slider>(R.id.rotationYSlider)
                val x = slider.width * 0.75f
                val y = slider.height / 2f
                val downTime = SystemClock.uptimeMillis()
                val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
                val up = MotionEvent.obtain(downTime, downTime + 16, MotionEvent.ACTION_UP, x, y, 0)
                slider.onTouchEvent(down)
                slider.onTouchEvent(up)
                down.recycle()
                up.recycle()
                assertNotEquals(
                    "0°",
                    activity.findViewById<TextView>(R.id.rotationYValue).text.toString()
                )
            }

            scenario.onActivity { activity ->
                activity.findViewById<View>(R.id.textTabButton).performClick()
                activity.findViewById<EditText>(R.id.contentInput).setText("Perspectiva")
                activity.findViewById<View>(R.id.boldCheckBox).performClick()
                activity.findViewById<View>(R.id.styleTabButton).performClick()
                activity.findViewById<View>(R.id.shadowCheckBox).performClick()
                activity.findViewById<View>(R.id.perspectiveTabButton).performClick()
                assertTrue(activity.findViewById<CheckBox>(R.id.boldCheckBox).isChecked)
                assertTrue(activity.findViewById<CheckBox>(R.id.shadowCheckBox).isChecked)
            }

            scenario.onActivity { activity ->
                activity.findViewById<View>(R.id.keyframeButton).performClick()
            }
            val addKeyframe = device.wait(
                Until.findObject(
                    By.text(instrumentation.targetContext.getString(R.string.add_keyframe))
                ),
                4000
            )
            assertNotNull("Menu de keyframe não apareceu", addKeyframe)
            addKeyframe!!.click()
            instrumentation.waitForIdleSync()

            scenario.onActivity { activity ->
                activity.findViewById<View>(R.id.playButton).performClick()
            }
            Thread.sleep(400)
            scenario.onActivity { activity ->
                assertNotEquals(
                    "O playhead não avançou",
                    "0:00.0 / 0:10.0",
                    activity.findViewById<TextView>(R.id.timeLabel).text.toString()
                )
                activity.findViewById<View>(R.id.playButton).performClick()
            }

            scenario.onActivity { activity ->
                val root = activity.window.decorView
                val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
                root.draw(Canvas(bitmap))
                val output = File(activity.getExternalFilesDir(null), "text3d_editor_ui.png")
                FileOutputStream(output).use { stream ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                }
                bitmap.recycle()
            }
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
