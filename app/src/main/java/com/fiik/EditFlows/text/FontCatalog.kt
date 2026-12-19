package com.fiik.EditFlows.text

import androidx.annotation.FontRes
import com.fiik.EditFlows.R

data class FontOption(
    val id: String,
    val displayName: String,
    val systemFamily: String? = null,
    @FontRes val fontRes: Int = 0
)

/**
 * Catálogo fixo: fontes incluídas no APK e famílias presentes no Android.
 * O id é gravado na camada e nunca muda; o nome serve apenas para exibição.
 */
object FontCatalog {
    private val bundled = listOf(
        FontOption("anton", "Anton", fontRes = R.font.anton),
        FontOption("bebas_neue", "Bebas Neue", fontRes = R.font.bebas_neue),
        FontOption("oswald", "Oswald", fontRes = R.font.oswald),
        FontOption("poppins", "Poppins", fontRes = R.font.poppins),
        FontOption("montserrat", "Montserrat", fontRes = R.font.montserrat),
        FontOption("playfair_display", "Playfair Display", fontRes = R.font.playfair_display),
        FontOption("lobster", "Lobster", fontRes = R.font.lobster),
        FontOption("pacifico", "Pacifico", fontRes = R.font.pacifico),
        FontOption("caveat", "Caveat", fontRes = R.font.caveat),
        FontOption("dancing_script", "Dancing Script", fontRes = R.font.dancing_script),
        FontOption("great_vibes", "Great Vibes", fontRes = R.font.great_vibes),
        FontOption("sacramento", "Sacramento", fontRes = R.font.sacramento),
        FontOption("bangers", "Bangers", fontRes = R.font.bangers),
        FontOption("permanent_marker", "Permanent Marker", fontRes = R.font.permanent_marker),
        FontOption("press_start_2p", "Press Start 2P", fontRes = R.font.press_start_2p),
        FontOption("russo_one", "Russo One", fontRes = R.font.russo_one),
        FontOption("alfa_slab_one", "Alfa Slab One", fontRes = R.font.alfa_slab_one),
        FontOption("abril_fatface", "Abril Fatface", fontRes = R.font.abril_fatface),
        FontOption("archivo_black", "Archivo Black", fontRes = R.font.archivo_black),
        FontOption("teko", "Teko", fontRes = R.font.teko),
        FontOption("fira_code", "Fira Code", fontRes = R.font.fira_code)
    )

    private val system = listOf(
        FontOption("sans-serif", "Sans Serif", systemFamily = "sans-serif"),
        FontOption("sans-serif-light", "Sans Light", systemFamily = "sans-serif-light"),
        FontOption("sans-serif-thin", "Sans Thin", systemFamily = "sans-serif-thin"),
        FontOption("sans-serif-medium", "Sans Medium", systemFamily = "sans-serif-medium"),
        FontOption("sans-serif-black", "Sans Black", systemFamily = "sans-serif-black"),
        FontOption("sans-serif-condensed", "Sans Condensed", systemFamily = "sans-serif-condensed"),
        FontOption(
            "sans-serif-condensed-light",
            "Condensed Light",
            systemFamily = "sans-serif-condensed-light"
        ),
        FontOption("sans-serif-smallcaps", "Small Caps", systemFamily = "sans-serif-smallcaps"),
        FontOption("serif", "Serif", systemFamily = "serif"),
        FontOption("serif-monospace", "Serif Mono", systemFamily = "serif-monospace"),
        FontOption("monospace", "Monospace", systemFamily = "monospace"),
        FontOption("casual", "Casual", systemFamily = "casual"),
        FontOption("cursive", "Cursive", systemFamily = "cursive")
    )

    val all: List<FontOption> = bundled + system

    val displayNames: List<String> = all.map { it.displayName }

    fun option(id: String): FontOption = all.firstOrNull { it.id == id } ?: all.first()
}
