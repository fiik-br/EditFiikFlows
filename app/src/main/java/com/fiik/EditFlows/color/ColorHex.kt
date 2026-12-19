package com.fiik.EditFlows.color

/**
 * Conversão de cores independente do Android para poder ser testada na JVM.
 * Aceita #RGB, #RRGGBB e #AARRGGBB (o # é opcional) e sempre formata
 * no padrão #AARRGGBB usado pelo editor.
 */
object ColorHex {
    fun parse(input: String?): Int? {
        val raw = input?.trim()?.removePrefix("#")?.uppercase() ?: return null
        if (raw.any { it !in '0'..'9' && it !in 'A'..'F' }) return null
        return try {
            when (raw.length) {
                3 -> {
                    val expanded = buildString {
                        raw.forEach { digit -> append(digit).append(digit) }
                    }
                    0xFF000000.toInt() or expanded.toLong(16).toInt()
                }
                6 -> 0xFF000000.toInt() or raw.toLong(16).toInt()
                8 -> raw.toLong(16).toInt()
                else -> null
            }
        } catch (_: NumberFormatException) {
            null
        }
    }

    fun format(color: Int): String = String.format("#%08X", color)

    fun formatRgb(color: Int): String = String.format("#%06X", color and 0x00FFFFFF)

    fun withAlpha(color: Int, alpha: Int): Int {
        val safeAlpha = alpha.coerceIn(0, 255)
        return (safeAlpha shl 24) or (color and 0x00FFFFFF)
    }

    fun alpha(color: Int): Int = (color ushr 24) and 0xFF
}
