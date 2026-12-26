package com.fiik.EditFlows.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateFlowTest {
    private fun info(version: String, notes: String = "- Novidade legal") = UpdateInfo(
        versionName = version,
        tagName = "v$version",
        title = "Versão $version",
        notes = notes,
        apkUrl = "https://example.com/app-$version.apk"
    )

    @Test
    fun newerReleaseOffersUpdate() {
        val action = UpdateFlow.resolve(
            info = info("0.0.7"),
            localVersion = "0.0.6",
            lastSeenVersion = "0.0.6",
            updatedInstall = false
        )
        assertTrue(action is UpdateAction.OfferUpdate)
        assertEquals("0.0.7", (action as UpdateAction.OfferUpdate).info.versionName)
    }

    @Test
    fun updateCheckFailureDoesNothing() {
        assertEquals(
            UpdateAction.None,
            UpdateFlow.resolve(null, "0.0.6", "0.0.5", updatedInstall = true)
        )
    }

    @Test
    fun equalVersionWithOldSeenShowsWhatsNew() {
        val action = UpdateFlow.resolve(
            info = info("0.0.6"),
            localVersion = "0.0.6",
            lastSeenVersion = "0.0.5",
            updatedInstall = false
        )
        assertTrue(action is UpdateAction.ShowWhatsNew)
    }

    @Test
    fun updatedInstallWithoutPreviousSeenShowsWhatsNew() {
        val action = UpdateFlow.resolve(
            info = info("0.0.6"),
            localVersion = "0.0.6",
            lastSeenVersion = null,
            updatedInstall = true
        )
        assertTrue(action is UpdateAction.ShowWhatsNew)
    }

    @Test
    fun freshInstallDoesNotShowWhatsNewAndMarksSeen() {
        val action = UpdateFlow.resolve(
            info = info("0.0.6"),
            localVersion = "0.0.6",
            lastSeenVersion = null,
            updatedInstall = false
        )
        assertEquals(UpdateAction.MarkSeen, action)
    }

    @Test
    fun versionAlreadySeenDoesNothing() {
        val action = UpdateFlow.resolve(
            info = info("0.0.6"),
            localVersion = "0.0.6",
            lastSeenVersion = "0.0.6",
            updatedInstall = true
        )
        assertEquals(UpdateAction.None, action)
    }

    @Test
    fun releaseWithoutNotesIsNotShown() {
        val action = UpdateFlow.resolve(
            info = info("0.0.6", notes = "   "),
            localVersion = "0.0.6",
            lastSeenVersion = "0.0.5",
            updatedInstall = true
        )
        assertEquals(UpdateAction.MarkSeen, action)
        assertFalse(
            UpdateFlow.shouldShowWhatsNew(
                info = info("0.0.6", notes = ""),
                localVersion = "0.0.6",
                lastSeenVersion = "0.0.5",
                updatedInstall = true
            )
        )
    }

    @Test
    fun olderReleaseOnGitHubDoesNotShowWrongNotes() {
        val action = UpdateFlow.resolve(
            info = info("0.0.5"),
            localVersion = "0.0.6",
            lastSeenVersion = null,
            updatedInstall = false
        )
        assertEquals(UpdateAction.None, action)
    }

    @Test
    fun shouldShowChecksVersionMatch() {
        assertFalse(
            UpdateFlow.shouldShowWhatsNew(
                info = info("0.0.5"),
                localVersion = "0.0.6",
                lastSeenVersion = "0.0.5",
                updatedInstall = true
            )
        )
    }

    @Test
    fun dontDisturbSuppressesAutomaticOfferAndWhatsNew() {
        assertEquals(
            UpdateAction.None,
            UpdateFlow.resolve(
                info = info("0.0.7"),
                localVersion = "0.0.6",
                lastSeenVersion = "0.0.6",
                updatedInstall = false,
                dontDisturb = true
            )
        )
        assertEquals(
            UpdateAction.None,
            UpdateFlow.resolve(
                info = info("0.0.6"),
                localVersion = "0.0.6",
                lastSeenVersion = "0.0.5",
                updatedInstall = true,
                dontDisturb = true
            )
        )
    }
}
