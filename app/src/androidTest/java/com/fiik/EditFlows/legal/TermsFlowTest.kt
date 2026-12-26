package com.fiik.EditFlows.legal

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.fiik.EditFlows.ProjectsActivity
import com.fiik.EditFlows.R
import com.fiik.EditFlows.update.ReleaseNotesRenderer
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TermsFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext

    @Before
    fun clearAcceptance() {
        context.getSharedPreferences(TermsAcceptance.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @After
    fun cleanUp() {
        clearAcceptance()
    }

    @Test
    fun documentsHaveBothSectionsAndRender() {
        val terms = LegalDocuments.termsOfUse(context)
        val privacy = LegalDocuments.privacyPolicy(context)
        val termsTitle = terms.lineSequence().first().removePrefix("# ").trim()
        val privacyTitle = privacy.lineSequence().first().removePrefix("# ").trim()
        assertTrue(termsTitle.isNotBlank())
        assertTrue(privacyTitle.isNotBlank())
        val text = ReleaseNotesRenderer.render(context, LegalDocuments.combined(context)).toString()
        assertTrue(text.contains(termsTitle))
        assertTrue(text.contains(privacyTitle))
        assertFalse("Marcador de heading não deveria aparecer", text.contains("##"))
        assertFalse("Negrito markdown não deveria aparecer", text.contains("**"))
    }

    @Test
    fun firstLaunchShowsTermsAndAcceptPersists() {
        assertFalse(TermsAcceptance.isAccepted(context))
        val scenario = ActivityScenario.launch(ProjectsActivity::class.java)
        try {
            val device = UiDevice.getInstance(instrumentation)
            assertTrue(
                "Diálogo de termos não apareceu",
                device.wait(
                    Until.hasObject(By.text(context.getString(R.string.terms_title))),
                    5000
                )
            )
            val termsHeading = LegalDocuments.termsOfUse(context)
                .lineSequence()
                .first()
                .removePrefix("# ")
                .trim()
            assertTrue(
                "Texto dos termos não apareceu no diálogo",
                device.wait(Until.hasObject(By.textContains(termsHeading)), 3000)
            )
            val accept = device.wait(Until.findObject(By.res("android:id/button1")), 4000)
            assertNotNull("Botão de aceite não encontrado", accept)
            accept.click()
            var accepted = TermsAcceptance.isAccepted(context)
            var attempts = 0
            while (!accepted && attempts < 30) {
                Thread.sleep(100)
                accepted = TermsAcceptance.isAccepted(context)
                attempts++
            }
            assertTrue("Aceite não foi persistido", accepted)
        } finally {
            scenario.close()
        }
    }

    @Test
    fun acceptedSkipsTermsDialogOnNextLaunch() {
        TermsAcceptance.accept(context)
        assertTrue(TermsAcceptance.isAccepted(context))
        val scenario = ActivityScenario.launch(ProjectsActivity::class.java)
        try {
            val device = UiDevice.getInstance(instrumentation)
            instrumentation.waitForIdleSync()
            assertNull(
                "Diálogo de termos não deveria reaparecer",
                device.findObject(By.text(context.getString(R.string.terms_title)))
            )
        } finally {
            scenario.close()
        }
    }
}
