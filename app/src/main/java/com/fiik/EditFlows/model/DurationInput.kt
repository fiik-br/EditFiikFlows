package com.fiik.EditFlows.model

import com.fiik.EditFlows.timeline.TimeFormat

/**
 * Parser e formato de duração digitável do projeto.
 * Entrada: minutos (inteiros) + segundos com até 3 casas decimais, com ponto
 * ou vírgula. A janela válida é [1.000, 3.600.000] ms; acima disso: null.
 */
object DurationInput {
    const val MIN_MS = EditorDocument.MIN_DURATION_MS
    const val MAX_MS = EditorDocument.MAX_DURATION_MS

    /** Parses "minutos" e "segundos" para ms, ou null quando inválido ou fora da faixa. */
    fun parse(minutes: String?, seconds: String?): Long? {
        val minutesValue = minutes?.trim()?.toLongOrNull() ?: return null
        val secondsValue = seconds?.trim()?.replace(',', '.')?.toDoubleOrNull() ?: return null
        val totalMs = (minutesValue * 60_000L) + (secondsValue * 1000.0).toLong()
        return if (totalMs in MIN_MS..MAX_MS) totalMs else null
    }

    /** Preenche os campos (minutos, segundos) a partir da duração em ms. */
    fun format(durationMs: Long): Pair<String, String> {
        val safe = durationMs.coerceIn(MIN_MS, MAX_MS)
        val minutes = safe / 60_000L
        val seconds = ((safe % 60_000L).toDouble() / 1000.0)
        return minutes.toString() to seconds.toString()
    }

    /** Resumo em clock, para exibição de texto: ex. "Duração: 0:10". */
    fun formatSummary(durationMs: Long): String = TimeFormat.clock(durationMs)
}
