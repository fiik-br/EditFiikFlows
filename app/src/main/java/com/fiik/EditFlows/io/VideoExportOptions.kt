package com.fiik.EditFlows.io

import java.io.Serializable
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class VideoResolution(val targetShortSide: Int) {
    ORIGINAL(0),
    P1080(1080),
    P720(720),
    P480(480)
}

enum class VideoQuality(val bitsPerPixel: Float) {
    HIGH(0.20f),
    MEDIUM(0.12f),
    LOW(0.07f)
}

/** Configuração final do arquivo MP4, em pixels e bits por segundo. */
data class VideoExportOptions(
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitrate: Int
) : Serializable {
    init {
        require(width > 1 && height > 1) { "Resolução inválida" }
        require(width % 2 == 0 && height % 2 == 0) { "Resolução deve ser par" }
        require(fps in 1..120) { "FPS inválido" }
        require(bitrate > 0) { "Bitrate inválido" }
    }
}

object VideoPresets {
    /**
     * Mantém a proporção da imagem e limita o lado maior a 4096 px, que é o
     * limite seguro da maioria dos encoders H.264 de celular.
     */
    fun dimensions(
        resolution: VideoResolution,
        sourceWidth: Int,
        sourceHeight: Int
    ): Pair<Int, Int> {
        require(sourceWidth > 0 && sourceHeight > 0)
        val scale = if (resolution == VideoResolution.ORIGINAL) {
            1f
        } else {
            resolution.targetShortSide.toFloat() / min(sourceWidth, sourceHeight)
        }
        var width = sourceWidth * scale
        var height = sourceHeight * scale
        val longest = max(width, height)
        if (longest > MAX_LONG_SIDE) {
            val cap = MAX_LONG_SIDE.toFloat() / longest
            width *= cap
            height *= cap
        }
        return even(width.roundToInt()) to even(height.roundToInt())
    }

    fun options(
        resolution: VideoResolution,
        fps: Int,
        quality: VideoQuality,
        sourceWidth: Int,
        sourceHeight: Int
    ): VideoExportOptions {
        val (width, height) = dimensions(resolution, sourceWidth, sourceHeight)
        val bitrate = (
            width.toLong() * height.toLong() * fps * quality.bitsPerPixel
            ).toLong().coerceIn(MIN_BITRATE, MAX_BITRATE).toInt()
        return VideoExportOptions(width, height, fps, bitrate)
    }

    private fun even(value: Int): Int =
        ((value / 2) * 2).coerceIn(2, MAX_LONG_SIDE)

    private const val MAX_LONG_SIDE = 4096
    private const val MIN_BITRATE = 500_000L
    private const val MAX_BITRATE = 40_000_000L
}
