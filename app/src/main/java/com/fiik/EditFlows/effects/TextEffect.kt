package com.fiik.EditFlows.effects

enum class EffectType {
    TYPEWRITER, APPEAR, FADE_IN, FADE_OUT, SLIDE_IN, ZOOM_POP, BOUNCE
}

data class TextEffect(
    val id: Long,
    val type: EffectType,
    val startMs: Long,
    val durationMs: Long,
    val enabled: Boolean = true
)
