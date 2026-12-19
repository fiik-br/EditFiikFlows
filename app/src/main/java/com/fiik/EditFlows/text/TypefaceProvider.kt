package com.fiik.EditFlows.text

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat

/**
 * Carrega e reutiliza os typefaces de camadas. Se um arquivo de fonte falhar,
 * cai para a família do sistema equivalente sem interromper a renderização.
 */
class TypefaceProvider(context: Context) {
    private val appContext = context.applicationContext
    private val cache = HashMap<String, Typeface>()

    fun typeface(fontId: String, bold: Boolean = false, italic: Boolean = false): Typeface {
        val base = cache.getOrPut(fontId) { load(fontId) }
        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        return Typeface.create(base, style)
    }

    private fun load(fontId: String): Typeface {
        val option = FontCatalog.option(fontId)
        if (option.fontRes != 0) {
            try {
                ResourcesCompat.getFont(appContext, option.fontRes)?.let { return it }
            } catch (_: Exception) {
                // A fonte empacotada pode estar corrompida; usa o fallback do sistema.
            }
        }
        return Typeface.create(option.systemFamily ?: "sans-serif", Typeface.NORMAL)
    }
}
