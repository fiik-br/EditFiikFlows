package com.fiik.EditFlows.effects

import com.fiik.EditFlows.model.TextLayer
import kotlin.math.exp
import kotlin.math.sin

data class EffectFrame(
    val text: String,
    val opacityMultiplier: Float,
    val xOffsetPx: Float,
    val yOffsetPx: Float,
    val scaleMultiplier: Float
)

/** Calcula o estado visual de uma camada em um instante, sem depender do Android. */
object EffectResolver {
    private const val CURSOR = "▌"
    private const val CURSOR_BLINK_MS = 500L

    fun resolve(layer: TextLayer, timeMs: Long, imageUnitPx: Float): EffectFrame {
        val enabledEffects = layer.effects.filter { it.enabled }
        if (enabledEffects.isEmpty()) {
            return EffectFrame(layer.text, 1f, 0f, 0f, 1f)
        }

        var opacity = 1f
        var xOffset = 0f
        var yOffset = 0f
        var scale = 1f
        var revealedText: String? = null
        var cursorVisible = false

        enabledEffects.forEach { effect ->
            val start = effect.startMs
            val duration = effect.durationMs.coerceAtLeast(1L)
            val end = start + duration
            val progress = ((timeMs - start).toFloat() / duration).coerceIn(0f, 1f)
            val active = timeMs in start until end

            when (effect.type) {
                EffectType.TYPEWRITER -> {
                    val count = if (timeMs < start) 0 else (progress * layer.text.length).toInt()
                    revealedText = layer.text.take(count)
                    cursorVisible = active && (timeMs / CURSOR_BLINK_MS) % 2L == 0L
                }
                EffectType.APPEAR -> if (timeMs < start) opacity = 0f
                EffectType.FADE_IN -> opacity *= if (timeMs < start) 0f else progress
                EffectType.FADE_OUT -> opacity *= if (timeMs < start) 1f else 1f - progress
                EffectType.SLIDE_IN -> {
                    val amount = if (timeMs < start) 1f else 1f - easeOutCubic(progress)
                    xOffset += -0.3f * imageUnitPx * amount
                }
                EffectType.ZOOM_POP -> {
                    val amount = if (timeMs < start) 0f else easeOutBack(progress)
                    scale *= 0.6f + 0.4f * amount
                }
                EffectType.BOUNCE -> {
                    val amount = if (!active) 0f else {
                        sin(progress * Math.PI).toFloat() * exp(-3f * progress)
                    }
                    yOffset += -0.08f * imageUnitPx * amount
                }
            }
        }

        val text = (revealedText ?: layer.text) + if (cursorVisible) CURSOR else ""
        return EffectFrame(
            text,
            opacity.coerceIn(0f, 1f),
            xOffset,
            yOffset,
            scale.coerceAtLeast(0.1f)
        )
    }

    private fun easeOutCubic(progress: Float): Float {
        val inverted = 1f - progress
        return 1f - inverted * inverted * inverted
    }

    private fun easeOutBack(progress: Float): Float {
        val overshoot = 1.70158f
        val shifted = progress - 1f
        return 1f + (overshoot + 1f) * shifted * shifted * shifted +
            overshoot * shifted * shifted
    }
}
