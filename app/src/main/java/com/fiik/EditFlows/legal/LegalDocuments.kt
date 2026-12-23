package com.fiik.EditFlows.legal

import android.content.Context
import com.fiik.EditFlows.R

/** Documentos legais exibidos e exigidos no primeiro acesso. */
object LegalDocuments {
    /** Incrementar quando os textos mudarem de forma relevante (gera novo aceite). */
    const val CURRENT_VERSION = 1

    fun termsOfUse(context: Context): String = read(context, R.raw.terms_of_use)

    fun privacyPolicy(context: Context): String = read(context, R.raw.privacy_policy)

    fun combined(context: Context): String =
        termsOfUse(context).trim() + "\n\n" + privacyPolicy(context).trim()

    private fun read(context: Context, resourceId: Int): String =
        context.resources.openRawResource(resourceId).bufferedReader().use { it.readText() }
}
