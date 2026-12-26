package com.fiik.EditFlows.io

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fiik.EditFlows.model.TextLayer
import com.fiik.EditFlows.grantLegacyStoragePermission
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImageExporterTest {

    @Before
    fun grantStoragePermission() {
        grantLegacyStoragePermission()
    }

    @Test
    fun exportsPngAndJpegAtOriginalResolution() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val background = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888)
        Canvas(background).drawColor(Color.rgb(40, 80, 140))
        val layer = TextLayer.create(1L, 1200, 800).copy(
            text = "3D",
            rotationY = 35f,
            outlineWidthPx = 4f,
            shadow = true
        )

        ExportFormat.values().forEach { format ->
            val uri = ImageExporter(context).export(background, listOf(layer), format)
            try {
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { input ->
                    android.graphics.BitmapFactory.decodeStream(input, null, bounds)
                }
                assertEquals(1200, bounds.outWidth)
                assertEquals(800, bounds.outHeight)
                context.contentResolver.query(
                    uri,
                    arrayOf(MediaStore.Images.Media.MIME_TYPE),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    cursor.moveToFirst()
                    assertEquals(format.mimeType, cursor.getString(0))
                }
            } finally {
                context.contentResolver.delete(uri, null, null)
            }
        }
        background.recycle()
    }
}
