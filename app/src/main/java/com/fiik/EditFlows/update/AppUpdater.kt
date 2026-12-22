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
                    when (val code = connection.responseCode) {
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
