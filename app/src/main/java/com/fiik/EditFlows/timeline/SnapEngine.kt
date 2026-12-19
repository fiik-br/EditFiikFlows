package com.fiik.EditFlows.timeline

import kotlin.math.abs

enum class SnapSource { PLAYHEAD, CLIP_EDGE, AUDIO_EDGE, KEYFRAME }

data class SnapTarget(val timeMs: Long, val source: SnapSource)

/** Encaixe magnético: playhead primeiro, depois bordas de clipes/áudio/keyframes. */
object SnapEngine {
    fun snap(
        candidateMs: Long,
        playheadMs: Long,
        clipEdges: List<Long>,
        audioEdges: List<Long>,
        keyframes: List<Long>,
        toleranceMs: Long
    ): SnapTarget? {
        val groups = listOf(
            SnapSource.PLAYHEAD to listOf(playheadMs),
            SnapSource.CLIP_EDGE to clipEdges,
            SnapSource.AUDIO_EDGE to audioEdges,
            SnapSource.KEYFRAME to keyframes
        )
        groups.forEach { (source, candidates) ->
            val closest = candidates.minByOrNull { abs(it - candidateMs) } ?: return@forEach
            if (abs(closest - candidateMs) <= toleranceMs) {
                return SnapTarget(closest, source)
            }
        }
        return null
    }
}
