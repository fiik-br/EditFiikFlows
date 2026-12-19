package com.fiik.EditFlows.io

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImageImporterTest {
    @Test
    fun importsPngFromRealContentResolver() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val resourceId = context.resources.getIdentifier("test_image", "raw", context.packageName)
        val uri = Uri.parse("android.resource://${context.packageName}/$resourceId")

        val bitmap = ImageImporter(context.contentResolver).import(uri)

        assertEquals(1200, bitmap.width)
        assertEquals(800, bitmap.height)
    }
}
