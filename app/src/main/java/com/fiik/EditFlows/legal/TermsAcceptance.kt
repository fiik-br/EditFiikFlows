package com.fiik.EditFlows.legal

import android.content.Context

/**
 * Persiste em SharedPreferences a aceitação dos Termos de Uso e da Política
 * de Privacidade na versão atual dos documentos.
 */
object TermsAcceptance {
    const val PREFS_NAME = "legal_acceptance"
    const val KEY_ACCEPTED_VERSION = "accepted_version"

    fun isAccepted(context: Context): Boolean {
        val acceptedVersion = context
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_ACCEPTED_VERSION, 0)
        return acceptedVersion >= LegalDocuments.CURRENT_VERSION
    }

    fun accept(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_ACCEPTED_VERSION, LegalDocuments.CURRENT_VERSION)
            .apply()
    }
}
