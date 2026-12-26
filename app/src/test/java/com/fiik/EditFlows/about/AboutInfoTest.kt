package com.fiik.EditFlows.about

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutInfoTest {
    @Test
    fun versionLabelShowsNameAndCode() {
        assertEquals("0.0.6 (6)", AboutInfo.versionLabel("0.0.6", 6))
    }

    @Test
    fun linksPointToThePublicRepositoryAndLicense() {
        assertEquals("https://github.com/fiik-br/EditFiikFlows", AboutInfo.REPOSITORY_URL)
        assertTrue(AboutInfo.ISSUES_URL.startsWith(AboutInfo.REPOSITORY_URL))
        assertTrue(AboutInfo.LICENSE_URL.contains("gpl-3.0"))
    }
}
