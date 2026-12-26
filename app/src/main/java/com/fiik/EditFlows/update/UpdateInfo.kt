package com.fiik.EditFlows.update

/**
 * Dados de uma release do GitHub usadas para o update in-app.
 *
 * @property versionName versão limpa, sem o "v" da tag (ex.: "0.0.3").
 * @property tagName tag exatamente como no GitHub (ex.: "v0.0.3").
 * @property title nome/título da release.
 * @property notes corpo da release (markdown).
 * @property apkUrl URL de download do asset `.apk`, ou null se a release não tiver APK.
 * @property apkSha256 hash SHA-256 (64 hex) do APK, vindo do `digest` do asset
 *   ou das notas da release; null quando a release não informa.
 */
data class UpdateInfo(
    val versionName: String,
    val tagName: String,
    val title: String,
    val notes: String,
    val apkUrl: String?,
    val apkSha256: String? = null
)
