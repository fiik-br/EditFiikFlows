package com.fiik.EditFlows.update

import android.content.Context

/** O que fazer depois de consultar a release mais recente do GitHub. */
sealed class UpdateAction {
    data class OfferUpdate(val info: UpdateInfo) : UpdateAction()
    data class ShowWhatsNew(val info: UpdateInfo) : UpdateAction()
    data object MarkSeen : UpdateAction()
    data object None : UpdateAction()
}

/** Regras puras da checagem automática e da tela de novidades. */
object UpdateFlow {
    private const val UPDATE_TIME_MARGIN_MS = 1_000L

    fun resolve(
        info: UpdateInfo?,
        localVersion: String,
        lastSeenVersion: String?,
        updatedInstall: Boolean,
        dontDisturb: Boolean = false
    ): UpdateAction {
        if (info == null) return UpdateAction.None
        if (UpdateChecker.isNewer(info.versionName, localVersion)) {
            return if (dontDisturb) UpdateAction.None else UpdateAction.OfferUpdate(info)
        }
        if (info.versionName != localVersion) return UpdateAction.None
        if (dontDisturb) return UpdateAction.None
        if (shouldShowWhatsNew(info, localVersion, lastSeenVersion, updatedInstall)) {
            return UpdateAction.ShowWhatsNew(info)
        }
        return if (lastSeenVersion != localVersion) UpdateAction.MarkSeen else UpdateAction.None
    }

    /**
     * Mostra as novidades uma vez quando a versão local é a mais recente e
     * ainda não foi vista. Instalação limpa não mostra; atualização por cima
     * de uma versão anterior mostra mesmo sem ter gravado a versão anterior.
     */
    fun shouldShowWhatsNew(
        info: UpdateInfo,
        localVersion: String,
        lastSeenVersion: String?,
        updatedInstall: Boolean
    ): Boolean {
        if (info.versionName != localVersion) return false
        if (lastSeenVersion == localVersion) return false
        if (info.notes.isBlank()) return false
        return lastSeenVersion != null || updatedInstall
    }

    /** Detecta instalação que foi atualizada por cima de uma versão anterior. */
    fun wasUpdatedInstall(context: Context): Boolean {
        return try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.lastUpdateTime > info.firstInstallTime + UPDATE_TIME_MARGIN_MS
        } catch (error: Exception) {
            false
        }
    }
}
