package com.fiik.EditFlows.update

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AppUpdaterVerifyTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val abcSha256 =
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    @Test
    fun `sha256 calculates lowercase hex`() {
        val file = temp.newFile("abc.bin").apply { writeText("abc") }
        assertEquals(abcSha256, AppUpdater.sha256(file))
    }

    @Test
    fun `verifyApk accepts matching hash and rejects mismatch or missing`() {
        val file = temp.newFile("app.apk").apply { writeText("abc") }
        assertEquals(
            ApkDownloadResult.Success,
            AppUpdater.verifyApk(file, "sha256:${abcSha256.uppercase()}")
        )
        assertEquals(
            ApkDownloadResult.ChecksumMismatch,
            AppUpdater.verifyApk(file, "0".repeat(64))
        )
        assertEquals(
            ApkDownloadResult.MissingChecksum,
            AppUpdater.verifyApk(file, null)
        )
        assertEquals(
            ApkDownloadResult.Failed,
            AppUpdater.verifyApk(File(temp.root, "nao-existe.apk"), abcSha256)
        )
    }
}
