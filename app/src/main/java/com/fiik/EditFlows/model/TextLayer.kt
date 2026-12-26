package com.fiik.EditFlows.model

import com.fiik.EditFlows.effects.TextEffect
import kotlin.math.min

enum class LayerTextAlign { LEFT, CENTER, RIGHT }

data class LayerKeyframe(
    val timeMs: Long,
    val xPx: Float,
    val yPx: Float,
    val scale: Float,
    val rotationX: Float,
    val rotationY: Float,
    val rotationZ: Float,
    val depthPx: Float,
    val opacity: Float
)

data class LayerTransform(
    val xPx: Float,
    val yPx: Float,
    val scale: Float,
    val rotationX: Float,
    val rotationY: Float,
    val rotationZ: Float,
    val depthPx: Float,
    val opacity: Float
)

data class TextLayer(
    val id: Long,
    val name: String,
    val text: String = "Texto",
    val fontFamily: String = "sans-serif",
    val textSizePx: Float,
    val color: Int = 0xFFFFFFFF.toInt(),
    val alignment: LayerTextAlign = LayerTextAlign.CENTER,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val outlineWidthPx: Float = 0f,
    val outlineColor: Int = 0xFF000000.toInt(),
    val shadow: Boolean = false,
    val opacity: Float = 1f,
    val letterSpacingEm: Float = 0f,
    val xPx: Float,
    val yPx: Float,
    val scale: Float = 1f,
    val rotationX: Float = 0f,
    val rotationY: Float = 0f,
    val rotationZ: Float = 0f,
    val depthPx: Float = 0f,
    val perspectivePx: Float,
    val startTimeMs: Long = 0L,
    val endTimeMs: Long = DEFAULT_CLIP_MS,
    val keyframes: List<LayerKeyframe> = emptyList(),
    val effects: List<TextEffect> = emptyList(),
    val visible: Boolean = true
) {
    val transform: LayerTransform
        get() = LayerTransform(
            xPx = xPx,
            yPx = yPx,
            scale = scale,
            rotationX = rotationX,
            rotationY = rotationY,
            rotationZ = rotationZ,
            depthPx = depthPx,
            opacity = opacity
        )

    val hasKeyframes: Boolean get() = keyframes.isNotEmpty()

    fun isActiveAt(timeMs: Long): Boolean {
        return visible && timeMs >= startTimeMs && timeMs < endTimeMs
    }

    /**
     * Estado visual no instante pedido. Entre dois keyframes há interpolação
     * linear; antes do primeiro e depois do último o valor é mantido.
     */
    fun resolveAt(timeMs: Long): TextLayer {
        if (keyframes.isEmpty()) return this
        val first = keyframes.first()
        val last = keyframes.last()
        if (timeMs <= first.timeMs) return applyKeyframe(first)
        if (timeMs >= last.timeMs) return applyKeyframe(last)

        var lower = first
        var upper = last
        for (index in 1 until keyframes.size) {
            val candidate = keyframes[index]
            if (candidate.timeMs >= timeMs) {
                lower = keyframes[index - 1]
                upper = candidate
                break
            }
        }
        val span = (upper.timeMs - lower.timeMs).toFloat()
        if (span <= 0f) return applyKeyframe(upper)
        val fraction = ((timeMs - lower.timeMs) / span).coerceIn(0f, 1f)
        return copy(
            xPx = lerp(lower.xPx, upper.xPx, fraction),
            yPx = lerp(lower.yPx, upper.yPx, fraction),
            scale = lerp(lower.scale, upper.scale, fraction),
            rotationX = lerp(lower.rotationX, upper.rotationX, fraction),
            rotationY = lerp(lower.rotationY, upper.rotationY, fraction),
            rotationZ = lerp(lower.rotationZ, upper.rotationZ, fraction),
            depthPx = lerp(lower.depthPx, upper.depthPx, fraction),
            opacity = lerp(lower.opacity, upper.opacity, fraction)
        )
    }

    /** Cria ou substitui o keyframe do instante usando os valores de [source]. */
    fun withKeyframe(timeMs: Long, source: TextLayer = this): TextLayer {
        val keyframe = LayerKeyframe(
            timeMs = timeMs.coerceAtLeast(0L),
            xPx = source.xPx,
            yPx = source.yPx,
            scale = source.scale,
            rotationX = source.rotationX,
            rotationY = source.rotationY,
            rotationZ = source.rotationZ,
            depthPx = source.depthPx,
            opacity = source.opacity
        )
        val merged = (keyframes.filterNot { it.timeMs == keyframe.timeMs } + keyframe)
            .sortedBy { it.timeMs }
        return copy(keyframes = merged)
    }

    fun withoutKeyframe(timeMs: Long): TextLayer {
        return copy(keyframes = keyframes.filterNot { it.timeMs == timeMs })
    }

    fun sanitized(
        imageWidth: Int,
        imageHeight: Int,
        durationMs: Long = DEFAULT_CLIP_MS
    ): TextLayer {
        require(imageWidth > 0 && imageHeight > 0)
        val unit = min(imageWidth, imageHeight).toFloat()
        val defaultSize = unit * 0.12f
        val safeTextSize = textSizePx.finiteOr(defaultSize).coerceIn(1f, unit * 2f)
        val safeDuration = durationMs.coerceAtLeast(1L)
        val safeStart = startTimeMs.coerceIn(0L, (safeDuration - 1L).coerceAtLeast(0L))
        val endFloor = minOf(safeStart + MIN_CLIP_MS, safeDuration)
        val safeEnd = endTimeMs.coerceIn(
            (endFloor).coerceAtLeast(safeStart + 1L).coerceAtMost(safeDuration),
            safeDuration
        )
        val cleanKeyframes = keyframes
            .map { keyframe ->
                LayerKeyframe(
                    timeMs = keyframe.timeMs.coerceIn(0L, safeDuration),
                    xPx = keyframe.xPx.finiteOr(xPx),
                    yPx = keyframe.yPx.finiteOr(yPx),
                    scale = keyframe.scale.finiteOr(1f).coerceIn(0.1f, 10f),
                    rotationX = keyframe.rotationX.finiteOr(0f).coerceIn(-80f, 80f),
                    rotationY = keyframe.rotationY.finiteOr(0f).coerceIn(-80f, 80f),
                    rotationZ = keyframe.rotationZ.finiteOr(0f).coerceIn(-180f, 180f),
                    depthPx = keyframe.depthPx.finiteOr(0f).coerceIn(-unit, unit),
                    opacity = keyframe.opacity.finiteOr(1f).coerceIn(0f, 1f)
                )
            }
            .associateBy { it.timeMs }
            .values
            .sortedBy { it.timeMs }

        val maxEffectStart = (safeEnd - MIN_EFFECT_MS).coerceAtLeast(safeStart)
        val cleanEffects = effects.map { effect ->
            val start = effect.startMs.coerceIn(safeStart, maxEffectStart)
            effect.copy(
                startMs = start,
                durationMs = effect.durationMs.coerceIn(
                    MIN_EFFECT_MS,
                    (safeEnd - start).coerceAtLeast(MIN_EFFECT_MS)
                )
            )
        }

        return copy(
            textSizePx = safeTextSize,
            opacity = opacity.finiteOr(1f).coerceIn(0f, 1f),
            outlineWidthPx = outlineWidthPx.finiteOr(0f).coerceIn(0f, safeTextSize * 0.2f),
            letterSpacingEm = letterSpacingEm.finiteOr(0f).coerceIn(-0.2f, 1f),
            xPx = xPx.finiteOr(imageWidth / 2f),
            yPx = yPx.finiteOr(imageHeight / 2f),
            scale = scale.finiteOr(1f).coerceIn(0.1f, 10f),
            rotationX = rotationX.finiteOr(0f).coerceIn(-80f, 80f),
            rotationY = rotationY.finiteOr(0f).coerceIn(-80f, 80f),
            rotationZ = rotationZ.finiteOr(0f).coerceIn(-180f, 180f),
            depthPx = depthPx.finiteOr(0f).coerceIn(-unit, unit),
            perspectivePx = perspectivePx.finiteOr(unit).coerceIn(unit * 0.25f, unit * 4f),
            startTimeMs = safeStart,
            endTimeMs = safeEnd,
            keyframes = cleanKeyframes,
            effects = cleanEffects
        )
    }

    private fun applyKeyframe(keyframe: LayerKeyframe): TextLayer {
        return copy(
            xPx = keyframe.xPx,
            yPx = keyframe.yPx,
            scale = keyframe.scale,
            rotationX = keyframe.rotationX,
            rotationY = keyframe.rotationY,
            rotationZ = keyframe.rotationZ,
            depthPx = keyframe.depthPx,
            opacity = keyframe.opacity
        )
    }

    private fun lerp(start: Float, end: Float, fraction: Float): Float {
        return start + (end - start) * fraction
    }

    private fun Float.finiteOr(fallback: Float) = if (isFinite()) this else fallback

    companion object {
        const val DEFAULT_CLIP_MS = 5000L
        const val MIN_CLIP_MS = 200L
        const val MIN_EFFECT_MS = 100L

        fun create(
            id: Long,
            imageWidth: Int,
            imageHeight: Int,
            durationMs: Long = DEFAULT_CLIP_MS,
            text: String = "Texto",
            name: String = "Texto $id"
        ): TextLayer {
            require(imageWidth > 0 && imageHeight > 0)
            val unit = min(imageWidth, imageHeight).toFloat()
            return TextLayer(
                id = id,
                name = name,
                text = text,
                textSizePx = unit * 0.12f,
                xPx = imageWidth / 2f,
                yPx = imageHeight / 2f,
                perspectivePx = unit,
                endTimeMs = durationMs
            )
        }
    }
}
