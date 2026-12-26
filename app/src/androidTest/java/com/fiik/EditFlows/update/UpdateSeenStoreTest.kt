package com.fiik.EditFlows.update

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpdateSeenStoreTest {
    @Test
    fun dontDisturbPersistsAndCanBeTurnedOff() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        UpdateSeenStore.setDontDisturb(context, false)
        assertFalse(UpdateSeenStore.isDontDisturb(context))
        UpdateSeenStore.setDontDisturb(context, true)
        assertTrue(UpdateSeenStore.isDontDisturb(context))
        UpdateSeenStore.setDontDisturb(context, false)
        assertFalse(UpdateSeenStore.isDontDisturb(context))
    }
}
