package com.fiik.EditFlows.update

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Consulta a release mais nova no GitHub (API pública, sem token) e compara
 * com a versão instalada. A lógica de parse/comparação é pura e testável na JVM;
 * [fetchLatest] é uma camada fina de HTTP.
 */
object UpdateChecker {
    const val RELEASES_API_URL =
        "https://api.github.com/repos/fiik-br/EditFiikFlows/releases/latest"

    /** Faz o parse do JSON de `releases/latest`. Retorna null se inválido ou sem tag. */
    fun parseLatestRelease(json: String): UpdateInfo? {
        val obj = try {
            JSONObject(json)
        } catch (error: Exception) {
            return null
        }
        val tagName = obj.optString("tag_name", "").trim()
        if (tagName.isEmpty()) return null
        val title = obj.optString("name", "").trim().ifEmpty { tagName }
        val notes = obj.optString("body", "")
        val apk = findApkAsset(obj.optJSONArray("assets"))
        return UpdateInfo(
            versionName = tagName.removePrefix("v").removePrefix("V"),
            tagName = tagName,
            title = title,
            notes = notes,
            apkUrl = apk?.url,
            apkSha256 = apk?.sha256 ?: extractSha256(notes)
        )
    }

    /** Asset `.apk` selecionado: URL de download e SHA-256 (se informado). */
    data class ApkAsset(val url: String, val sha256: String?)

    /** Primeiro asset `.apk` (case-insensitive) com URL de download. */
    fun findApkAsset(assets: JSONArray?): ApkAsset? {
        if (assets == null) return null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name", "")
            val url = asset.optString("browser_download_url", "")
            if (name.endsWith(".apk", ignoreCase = true) && url.isNotBlank()) {
                val digest = if (asset.isNull("digest")) "" else asset.optString("digest", "")
                val fromDigest = digest.trim()
                    .takeIf { it.startsWith("sha256:", ignoreCase = true) }
                    ?.substringAfter(':')
                    ?.let(::normalizeSha256)
                return ApkAsset(url, fromDigest)
            }
        }
        return null
    }

    /** Primeiro asset `.apk` (case-insensitive) com URL de download. */
    fun findApkAssetUrl(assets: JSONArray?): String? = findApkAsset(assets)?.url

    /** Normaliza um SHA-256 hexadecimal de 64 dígitos; null se inválido. */
    fun normalizeSha256(value: String?): String? {
        val hex = value?.trim()?.lowercase()
            ?.removePrefix("sha256:")
            ?: return null
        return hex.takeIf { it.length == 64 && it.all { ch -> ch in "0123456789abcdef" } }
    }

    /** Extrai a soma SHA-256 das notas da release (ex.: `SHA-256: <64 hex>`). */
    fun extractSha256(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val match = Regex("(?i)sha-?256[^0-9a-f]{0,24}([0-9a-f]{64})").find(text)
            ?: return null
        return normalizeSha256(match.groupValues[1])
    }

    /**
     * Compara versões no estilo semver ("0.0.10" > "0.0.2"). Ignora o prefixo "v"
     * e sufixos de pré-lançamento ("0.0.3-beta" conta como "0.0.3").
     */
    fun isNewer(remoteVersionName: String, localVersionName: String): Boolean {
        val remote = parseVersion(remoteVersionName)
        val local = parseVersion(localVersionName)
        val length = maxOf(remote.size, local.size)
        for (i in 0 until length) {
            val r = remote.getOrElse(i) { 0 }
            val l = local.getOrElse(i) { 0 }
            if (r != l) return r > l
        }
        return false
    }

    private fun parseVersion(value: String): List<Int> {
        return value.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore("-")
            .split(".")
            .map { segment ->
                segment.trim().takeWhile { it.isDigit() }.toIntOrNull() ?: 0
            }
    }

    /** Busca a release mais nova. Retorna null em qualquer falha (offline, rate limit, etc.). */
    fun fetchLatest(): UpdateInfo? {
        return try {
            val connection = URL(RELEASES_API_URL).openConnection() as HttpURLConnection
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "EditFlows-Android")
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                parseLatestRelease(body)
            } finally {
                connection.disconnect()
            }
        } catch (error: Exception) {
            null
        }
    }
}
