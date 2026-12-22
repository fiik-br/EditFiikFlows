package com.fiik.EditFlows.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    private val releaseJson = """
        {
          "tag_name": "v0.0.3",
          "name": "EditFiikFlows 0.0.3",
          "body": "Notas da versão.",
          "assets": [
            { "name": "README.txt", "browser_download_url": "https://exemplo/readme.txt" },
            { "name": "EditFlows-0.0.3.apk", "browser_download_url": "https://exemplo/EditFlows-0.0.3.apk" }
          ]
        }
    """.trimIndent()

    @Test
    fun `parse extrai tag titulo notas e apk`() {
        val info = UpdateChecker.parseLatestRelease(releaseJson)
        assertEquals("0.0.3", info?.versionName)
        assertEquals("v0.0.3", info?.tagName)
        assertEquals("EditFiikFlows 0.0.3", info?.title)
        assertEquals("Notas da versão.", info?.notes)
        assertEquals("https://exemplo/EditFlows-0.0.3.apk", info?.apkUrl)
    }

    @Test
    fun `parse ignora assets que nao sao apk`() {
        val json = """
            { "tag_name": "v1.2.3", "assets": [ { "name": "notas.txt", "browser_download_url": "https://exemplo/a" } ] }
        """.trimIndent()
        val info = UpdateChecker.parseLatestRelease(json)
        assertEquals("1.2.3", info?.versionName)
        assertNull(info?.apkUrl)
    }

    @Test
    fun `parse aceita apk em maiusculas`() {
        val json = """
            { "tag_name": "v1.0.0", "assets": [ { "name": "APP.APK", "browser_download_url": "https://exemplo/app" } ] }
        """.trimIndent()
        assertEquals("https://exemplo/app", UpdateChecker.parseLatestRelease(json)?.apkUrl)
    }

    @Test
    fun `parse retorna null para json invalido ou sem tag`() {
        assertNull(UpdateChecker.parseLatestRelease("não é json"))
        assertNull(UpdateChecker.parseLatestRelease("""{ "name": "sem tag" }"""))
        assertNull(UpdateChecker.parseLatestRelease("""{ "tag_name": "   " }"""))
    }

    @Test
    fun `parse usa o nome da tag quando name esta vazio`() {
        val json = """{ "tag_name": "v0.1.0", "name": "" }"""
        assertEquals("v0.1.0", UpdateChecker.parseLatestRelease(json)?.title)
    }

    @Test
    fun `findApkAssetUrl lida com array nulo`() {
        assertNull(UpdateChecker.findApkAssetUrl(null))
    }

    @Test
    fun `isNewer compara numericamente e nao lexicograficamente`() {
        assertTrue(UpdateChecker.isNewer("0.0.3", "0.0.2"))
        assertTrue(UpdateChecker.isNewer("0.0.10", "0.0.2"))
        assertTrue(UpdateChecker.isNewer("1.0.0", "0.9.9"))
        assertFalse(UpdateChecker.isNewer("0.0.2", "0.0.2"))
        assertFalse(UpdateChecker.isNewer("0.0.1", "0.0.2"))
    }

    @Test
    fun `isNewer ignora prefixo v e sufixo de pre-lançamento`() {
        assertTrue(UpdateChecker.isNewer("v0.0.3", "0.0.2"))
        assertTrue(UpdateChecker.isNewer("0.0.3-beta", "0.0.2"))
        assertFalse(UpdateChecker.isNewer("v0.0.2", "0.0.2"))
    }

    @Test
    fun `isNewer trata tamanhos diferentes e valores ausentes`() {
        assertTrue(UpdateChecker.isNewer("0.1", "0.0.9"))
        assertFalse(UpdateChecker.isNewer("0.1", "0.1.0"))
        assertTrue(UpdateChecker.isNewer("0.0.2", "abc"))
        assertFalse(UpdateChecker.isNewer("abc", "0.0.2"))
    }
}
