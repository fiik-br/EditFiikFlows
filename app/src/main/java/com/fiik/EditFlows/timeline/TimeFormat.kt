package com.fiik.EditFlows.timeline

import java.util.Locale

/** Formatação de tempo usada pela régua e pelos controles da timeline. */
object TimeFormat {
    /** Ex.: 0:05.2 */
    fun clock(timeMs: Long): String {
        val safe = timeMs.coerceAtLeast(0L)
        val minutes = safe / 60_000L
        val seconds = (safe / 1_000L) % 60L
        val tenths = (safe % 1_000L) / 100L
        return String.format(Locale.US, "%d:%02d.%d", minutes, seconds, tenths)
    }

    /** Ex.: 1:30 ou 0:00.5 quando a régua mostra frações. */
    fun rulerLabel(timeMs: Long, showTenths: Boolean): String {
        val safe = timeMs.coerceAtLeast(0L)
        val minutes = safe / 60_000L
        val seconds = (safe / 1_000L) % 60L
        return if (showTenths) {
            String.format(Locale.US, "%d:%02d.%d", minutes, seconds, (safe % 1_000L) / 100L)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }
}
