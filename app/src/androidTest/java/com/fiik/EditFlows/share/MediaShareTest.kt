package com.fiik.EditFlows.share

import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MediaShareTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun sendIntentCarriesStreamTypeAndReadGrant() {
        val uri = Uri.parse("content://com.fiik.EditFlows.test/media/1")
        val intent = MediaShare.sendIntent(uri, "image/png")

        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals("image/png", intent.type)
        @Suppress("DEPRECATION")
        assertEquals(uri, intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertNotNull("ClipData ajuda a conceder leitura em Androids antigos", intent.clipData)
        assertEquals(uri, intent.clipData?.getItemAt(0)?.uri)
    }

    @Test
    fun chooserWrapsSendIntentWithTitle() {
        val uri = Uri.parse("content://com.fiik.EditFlows.test/media/2")
        val chooser = MediaShare.chooser(context, uri, "video/mp4")

        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val target = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull("Chooser deveria conter o ACTION_SEND", target)
        assertEquals(Intent.ACTION_SEND, target?.action)
        assertEquals("video/mp4", target?.type)
        assertTrue(chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertNotNull(chooser.getCharSequenceExtra(Intent.EXTRA_TITLE))
    }
}
