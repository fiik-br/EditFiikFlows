package com.fiik.EditFlows.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Resultado do download com validação de integridade do APK. */
enum class ApkDownloadResult { Success, Failed, ChecksumMismatch, MissingChecksum }

/** Baixa o APK de uma release e abre o instalador do Android. */
object AppUpdater {
    const val FILE_PROVIDER_SUFFIX = ".fileprovider"

    /**
     * Baixa [url] para [dest], seguindo redirecionamentos (o GitHub manda o
     * download do asset para um CDN assinado). Retorna true em sucesso.
     */
    fun downloadApk(url: String, dest: File): Boolean {
        var currentUrl = url
        try {
            repeat(6) {
                val connection = URL(currentUrl).openConnection() as HttpURLConnection
                connection.connectTimeout = 15000
                connection.readTimeout = 60000
                connection.instanceFollowRedirects = false
                try {
                    when (connection.responseCode) {
                        in 300..399 -> {
                            currentUrl = connection.getHeaderField("Location") ?: return false
                        }
                        200 -> {
                            dest.parentFile?.mkdirs()
                            dest.outputStream().use { output ->
                                connection.inputStream.use { input -> input.copyTo(output) }
                            }
                            return dest.length() > 0
                        }
                        else -> return false
                    }
                } finally {
                    connection.disconnect()
                }
            }
            return false
        } catch (error: Exception) {
            return false
        }
    }

    /** Calcula o SHA-256 de um arquivo em hexadecimal minúsculo. */
    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Confere o SHA-256 de um arquivo já baixado contra o hash esperado. */
    fun verifyApk(file: File, expectedSha256: String?): ApkDownloadResult {
        if (!file.isFile) return ApkDownloadResult.Failed
        val expected = UpdateChecker.normalizeSha256(expectedSha256)
            ?: return ApkDownloadResult.MissingChecksum
        val actual = try {
            sha256(file)
        } catch (error: Exception) {
            return ApkDownloadResult.Failed
        }
        return if (actual == expected) {
            ApkDownloadResult.Success
        } else {
            ApkDownloadResult.ChecksumMismatch
        }
    }

    /**
     * Baixa o APK e valida contra o SHA-256 esperado. Um hash ausente ou
     * divergente descarta o arquivo (falha fechada).
     */
    fun downloadVerified(
        url: String,
        dest: File,
        expectedSha256: String?
    ): ApkDownloadResult {
        if (!downloadApk(url, dest)) {
            dest.delete()
            return ApkDownloadResult.Failed
        }
        val result = verifyApk(dest, expectedSha256)
        if (result != ApkDownloadResult.Success) dest.delete()
        return result
    }

    /** Pode solicitar instalação de apps (Android 8+ exige a permissão concedida pelo usuário). */
    fun canRequestInstall(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        return context.packageManager.canRequestPackageInstalls()
    }

    /** Abre a tela do sistema para conceder "instalar apps desconhecidos". */
    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** Dispara o instalador do Android para o APK baixado. */
    fun installApk(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}$FILE_PROVIDER_SUFFIX",
            apk
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
